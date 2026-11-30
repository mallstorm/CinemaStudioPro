package com.mallstorm.cinemastudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

private suspend fun <T> aiWork(block: () -> T): Result<T> = try {
    Result.success(withContext(Dispatchers.IO) { block() })
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(Exception(when (error) {
        is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException ->
            uiText(R.string.ai_no_network)
        else -> error.message ?: uiText(R.string.ai_bad_answer)
    }))
}

@Composable
private fun Busy(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        CircularProgressIndicator(Modifier.size(14.dp), CinemaPalette.Accent, 2.dp)
        WorkspaceText(label)
    }
}

@Composable
internal fun AiConnectionDrawer(onClose: () -> Unit) {
    val context = LocalContext.current
    val saved = remember { AiConnectionStore.load(context) }
    var address by remember { mutableStateOf(saved.address) }
    var model by remember { mutableStateOf(saved.model) }
    var key by remember { mutableStateOf("") }
    var stored by remember { mutableStateOf(saved.key.isNotBlank()) }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun store(): AiConnection? = runCatching { AiConnectionStore.save(context, address, model, key) }
        .onSuccess { address = it.address; stored = it.key.isNotBlank(); key = "" }
        .onFailure { message = it.message.orEmpty() }.getOrNull()
    StudioDrawer(uiText(R.string.ai_connection), onClose, width = 340.dp, footer = {
        if (message.isNotEmpty()) WorkspaceText(message, color = CinemaPalette.Accent, maxLines = 3)
        WorkspaceAction(uiText(R.string.ui_b4d30cae5289), Modifier.fillMaxWidth(), active = true, enabled = !busy) {
            store()?.let { message = uiText(if (it.ready) R.string.ai_saved else R.string.ai_saved_incomplete) }
        }
    }) {
        WorkspaceText(uiText(R.string.ai_about))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("OpenAI" to "https://api.openai.com/v1", "OpenRouter" to "https://openrouter.ai/api/v1").forEach { (name, url) ->
                WorkspaceAction(name, Modifier.weight(1f), active = address == url) { address = url; models = emptyList() }
            }
        }
        WorkspaceField(address, uiText(R.string.ai_address), { address = it }, Modifier.fillMaxWidth())
        OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true, shape = CinemaPalette.Shape,
            visualTransformation = PasswordVisualTransformation(),
            label = { Text(uiText(if (stored) R.string.ai_key_stored else R.string.ai_key), fontSize = 11.sp) })
        if (stored) WorkspaceAction(uiText(R.string.ai_key_forget), Modifier.fillMaxWidth(), icon = "trash", danger = true) {
            AiConnectionStore.forgetKey(context); stored = false; message = ""
        }
        WorkspaceField(model, uiText(R.string.ai_model), { model = it }, Modifier.fillMaxWidth())
        WorkspaceAction(uiText(R.string.ai_models), Modifier.fillMaxWidth(), enabled = !busy) {
            val connection = store() ?: return@WorkspaceAction
            busy = true; message = ""
            scope.launch {
                aiWork { aiModels(connection) }
                    .onSuccess { models = it; message = uiText(R.string.ai_models_found, it.size) }
                    .onFailure { message = it.message.orEmpty() }
                busy = false
            }
        }
        if (busy) Busy(uiText(R.string.ai_waiting))
        // Typing a part of the name narrows the list.
        val shown = models.filter { model in models || it.contains(model, ignoreCase = true) }
        shown.take(60).forEach { name ->
            WorkspaceAction(name, Modifier.fillMaxWidth(), active = name == model) { model = name }
        }
        if (shown.size > 60) WorkspaceText(uiText(R.string.ai_models_more, shown.size - 60))
    }
}

/** A frame of the clip, at most [limit] pixels on the long side, as JPEG. */
private fun frameJpeg(path: String, atUs: Long, limit: Int = 768): Pair<Bitmap, ByteArray>? = runCatching {
    val image = path.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg")
    val frame = if (image) BitmapFactory.decodeFile(path) else {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally { retriever.release() }
    }
    val full = requireNotNull(frame)
    val scale = minOf(1f, limit.toFloat() / maxOf(full.width, full.height))
    val small = Bitmap.createScaledBitmap(full, (full.width * scale).roundToInt().coerceAtLeast(1),
        (full.height * scale).roundToInt().coerceAtLeast(1), true)
    val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    small to bytes
}.getOrNull()

@Composable
internal fun AiColorDrawer(path: String, atUs: Long, onApply: (AiColorProposal) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var setup by remember { mutableStateOf(false) }
    if (setup) {
        AiConnectionDrawer { setup = false }
        return
    }
    val connection = remember { AiConnectionStore.load(context) }
    var frame by remember { mutableStateOf<Pair<Bitmap, ByteArray>?>(null) }
    LaunchedEffect(path, atUs) { frame = withContext(Dispatchers.IO) { frameJpeg(path, atUs) } }
    var wish by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf<AiColorProposal?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    StudioDrawer(uiText(R.string.ai_color), onClose, width = 300.dp, dim = false, footer = {
        val found = proposal
        if (found != null) WorkspaceAction(uiText(R.string.ai_apply), Modifier.fillMaxWidth(), active = true) { onApply(found) }
        if (!connection.ready) WorkspaceAction(uiText(R.string.ai_connect), Modifier.fillMaxWidth(), icon = "settings", active = true) { setup = true }
        else WorkspaceAction(uiText(R.string.ai_pick_color), Modifier.fillMaxWidth(), icon = "sun",
            active = found == null, enabled = !busy && frame != null) {
            val jpeg = frame?.second ?: return@WorkspaceAction
            busy = true; message = ""; proposal = null
            scope.launch {
                val request = wish.ifBlank { "Сделай кадр выразительным и естественным." }
                aiWork { parseColorProposal(aiChat(connection, AI_COLOR_SYSTEM, request, jpeg)) }
                    .onSuccess { proposal = it }
                    .onFailure { message = it.message.orEmpty() }
                busy = false
            }
        }
    }) {
        frame?.first?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 110.dp).clip(CinemaPalette.Shape))
        }
        if (!connection.ready) WorkspaceText(uiText(R.string.ai_not_connected))
        else {
            WorkspaceField(wish, uiText(R.string.ai_wish), { wish = it }, Modifier.fillMaxWidth(), singleLine = false)
            WorkspaceText(uiText(R.string.ai_frame_notice, connection.host))
        }
        if (busy) Busy(uiText(R.string.ai_waiting))
        if (message.isNotEmpty()) WorkspaceText(message, color = CinemaPalette.Danger)
        proposal?.let { found ->
            WorkspaceHeading("${found.look.label} · ${(found.strength * 100).roundToInt()}%")
            if (found.comment.isNotBlank()) WorkspaceText(found.comment, color = CinemaPalette.Text)
        }
    }
}

@Composable
internal fun AiWriterDrawer(project: Project, onClose: () -> Unit) {
    val context = LocalContext.current
    var setup by remember { mutableStateOf(false) }
    if (setup) {
        AiConnectionDrawer { setup = false }
        return
    }
    val connection = remember { AiConnectionStore.load(context) }
    var request by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    StudioDrawer(uiText(R.string.ai_writer), onClose, width = 360.dp, footer = {
        if (!connection.ready) WorkspaceAction(uiText(R.string.ai_connect), Modifier.fillMaxWidth(), icon = "settings", active = true) { setup = true }
        else WorkspaceAction(uiText(R.string.ai_ask), Modifier.fillMaxWidth(), active = true,
            enabled = !busy && request.isNotBlank()) {
            busy = true; message = ""
            scope.launch {
                val system = "Ты помощник автора видео. Отвечай по-русски, кратко и по делу, без разметки Markdown. " +
                    "Тип проекта: ${project.mode}. Название: ${project.name}."
                aiWork { aiChat(connection, system, request) }
                    .onSuccess { answer = it }
                    .onFailure { message = it.message.orEmpty() }
                busy = false
            }
        }
    }) {
        if (!connection.ready) WorkspaceText(uiText(R.string.ai_not_connected))
        else {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(R.string.ai_idea_titles to R.string.ai_idea_titles_request,
                    R.string.ai_idea_script to R.string.ai_idea_script_request,
                    R.string.ai_idea_plan to R.string.ai_idea_plan_request).forEach { (label, text) ->
                    WorkspaceAction(uiText(label), Modifier.weight(1f)) { request = uiText(text) }
                }
            }
            WorkspaceField(request, uiText(R.string.ai_request), { request = it }, Modifier.fillMaxWidth(), singleLine = false)
            WorkspaceText(uiText(R.string.ai_text_notice, connection.host))
        }
        if (busy) Busy(uiText(R.string.ai_waiting))
        if (message.isNotEmpty()) WorkspaceText(message, color = CinemaPalette.Danger)
        if (answer.isNotEmpty()) {
            WorkspaceText(answer, color = CinemaPalette.Text)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                WorkspaceAction(uiText(R.string.ai_copy), Modifier.weight(1f)) { clipboard.setText(AnnotatedString(answer)) }
                WorkspaceAction(uiText(R.string.ai_to_prompter), Modifier.weight(1f)) {
                    StudioSettings.prefs(context, project.id).edit().putString("prompter_text", answer).apply()
                    message = ""; request = ""
                    answer = uiText(R.string.ai_in_prompter)
                }
            }
        }
    }
}
