package com.mallstorm.cinemastudio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Optional assistant over the OpenAI-compatible chat API, which OpenAI, OpenRouter and most
 * gateways offer. The app ships no key; nothing is sent until the user asks.
 */
internal data class AiConnection(val address: String, val model: String, val key: String) {
    val ready get() = address.isNotBlank() && model.isNotBlank() && key.isNotBlank()
    val host: String get() = runCatching { URL(address).host }.getOrDefault("")
}

/** HTTPS only, without a trailing slash or the endpoint path. */
internal fun normalizeAiAddress(text: String): String {
    val address = text.trim().trimEnd('/').removeSuffix("/chat/completions").trimEnd('/')
    val url = runCatching { URL(address) }.getOrNull()
    require(url != null && url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null) {
        uiText(R.string.ai_address_invalid)
    }
    return address
}

/** The key is encrypted with a non-exportable Android Keystore key. */
internal object AiConnectionStore {
    private const val ALIAS = "cinema_ai_connection"
    private fun prefs(context: Context) = context.getSharedPreferences("ai_connection", Context.MODE_PRIVATE)

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun load(context: Context): AiConnection {
        val saved = prefs(context)
        val key = runCatching {
            val (iv, data) = requireNotNull(saved.getString("key", null)).split(':')
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrDefault("")
        return AiConnection(saved.getString("address", "").orEmpty(), saved.getString("model", "").orEmpty(), key)
    }

    /**
     * A blank [newKey] keeps the stored key only while the server stays the same, so a key is
     * never sent to a different host than the one it was entered for.
     */
    fun save(context: Context, address: String, model: String, newKey: String): AiConnection {
        val previous = load(context)
        val next = AiConnection(normalizeAiAddress(address), model.trim(), newKey.trim())
        val key = next.key.ifBlank { previous.key.takeIf { previous.host == next.host }.orEmpty() }
        val edit = prefs(context).edit().putString("address", next.address).putString("model", next.model)
        if (key.isBlank()) edit.remove("key") else {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secret())
            val data = cipher.doFinal(key.toByteArray(Charsets.UTF_8))
            edit.putString("key", Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(data, Base64.NO_WRAP))
        }
        check(edit.commit())
        return next.copy(key = key)
    }

    fun forgetKey(context: Context) { prefs(context).edit().remove("key").commit() }
}

private fun aiCall(connection: AiConnection, path: String, body: JSONObject?): JSONObject {
    require(connection.key.isNotBlank()) { uiText(R.string.ai_not_connected) }
    val http = URL(normalizeAiAddress(connection.address) + path).openConnection() as HttpURLConnection
    try {
        http.connectTimeout = 20_000
        http.readTimeout = 90_000
        // A redirect would carry the key to another address.
        http.instanceFollowRedirects = false
        http.setRequestProperty("Authorization", "Bearer ${connection.key}")
        http.setRequestProperty("Accept", "application/json")
        if (body != null) {
            http.requestMethod = "POST"
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            http.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = http.responseCode
        val stream = if (code in 200..299) http.inputStream else http.errorStream
        val text = stream?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16384)
            while (out.size() < 4_000_000) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
            }
            out.toString("UTF-8")
        }.orEmpty()
        if (code !in 200..299) {
            val reason = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault("")
            error(uiText(R.string.ai_server_error, code, reason.replace(connection.key, "***").take(200)))
        }
        return runCatching { JSONObject(text) }.getOrNull() ?: error(uiText(R.string.ai_bad_answer))
    } finally {
        http.disconnect()
    }
}

internal fun aiModels(connection: AiConnection): List<String> {
    val data = aiCall(connection, "/models", null).optJSONArray("data") ?: return emptyList()
    return (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("id")?.takeIf(String::isNotBlank) }
        .sorted()
}

internal fun aiChatRequest(model: String, system: String, text: String, jpeg: ByteArray?): JSONObject {
    val content: Any = if (jpeg == null) text else JSONArray()
        .put(JSONObject().put("type", "text").put("text", text))
        .put(JSONObject().put("type", "image_url").put("image_url",
            JSONObject().put("url", "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP))))
    return JSONObject().put("model", model).put("messages", JSONArray()
        .put(JSONObject().put("role", "system").put("content", system))
        .put(JSONObject().put("role", "user").put("content", content)))
}

internal fun aiChat(connection: AiConnection, system: String, text: String, jpeg: ByteArray? = null): String {
    require(connection.ready) { uiText(R.string.ai_not_connected) }
    val answer = aiCall(connection, "/chat/completions", aiChatRequest(connection.model, system, text, jpeg))
    return answer.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
        ?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: error(uiText(R.string.ai_bad_answer))
}

internal data class AiColorProposal(
    val look: StudioLook, val strength: Float, val values: Map<String, Float>, val comment: String,
) {
    fun parameters(): Map<String, Float> = values + mapOf("look" to look.code.toFloat(), "lookStrength" to strength)
}

private val AI_COLOR_KEYS = listOf("exposure", "contrast", "saturation", "shadows", "highlights", "temperature", "tint")

internal val AI_COLOR_SYSTEM = """
Ты колорист видеомонтажа. По кадру и пожеланию предложи цветокоррекцию.
Ответь только одним объектом JSON без пояснений вокруг:
{"look":"NONE","strength":1.0,"exposure":0.0,"contrast":0.0,"saturation":0.0,"shadows":0.0,"highlights":0.0,"temperature":0.0,"tint":0.0,"comment":""}
look: одно из ${StudioLook.entries.joinToString { it.name }}. strength: 0..1. exposure: -2..2.
Остальные числа: -1..1, обычно в пределах -0.4..0.4. comment: одно-два предложения по-русски.
""".trim()

/** Accepts only known fields and clamps them, whatever the model returns. */
internal fun parseColorProposal(answer: String): AiColorProposal {
    val start = answer.indexOf('{')
    val end = answer.lastIndexOf('}')
    val json = if (start >= 0 && end > start) runCatching { JSONObject(answer.substring(start, end + 1)) }.getOrNull() else null
    require(json != null && (json.has("look") || AI_COLOR_KEYS.any(json::has))) { uiText(R.string.ai_bad_answer) }
    fun number(key: String, fallback: Float, limit: Float, floor: Float = -limit): Float {
        val value = json.optDouble(key, fallback.toDouble()).toFloat()
        return if (value.isFinite()) value.coerceIn(floor, limit) else fallback
    }
    val name = json.optString("look").uppercase(java.util.Locale.ROOT)
    return AiColorProposal(
        StudioLook.entries.firstOrNull { it.name == name } ?: StudioLook.NONE,
        number("strength", 1f, 1f, 0f),
        AI_COLOR_KEYS.associateWith { number(it, 0f, if (it == "exposure") 2f else if (it == "contrast") .9f else 1f) },
        json.optString("comment").take(400),
    )
}
