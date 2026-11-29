package com.mallstorm.cinemastudio

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private data class MixerChannel(val gain: Float, val mute: Boolean, val solo: Boolean)

@Composable
internal fun SoundScreen(store: ProjectStore, project: Project) {
    val context = LocalContext.current
    val prefs = remember(project.id) { StudioSettings.prefs(context, project.id) }
    val tracks = remember(project.id) { store.tracks(project.id).filter { it.kind == "audio" || it.kind == "video" } }
    val activeTracks = remember(project.id) { store.timeline(project.id).filter {clip->tracks.any {it.id==clip.track && (it.kind=="audio" || clip.embeddedAudio)}}.map {it.track}.toSet() }
    var showAll by rememberSaveable { mutableStateOf(true) }
    var selectedId by rememberSaveable { mutableStateOf(tracks.firstOrNull { it.kind == "audio" }?.id ?: tracks.firstOrNull()?.id) }
    val visibleTracks = tracks.filter { showAll || it.id in activeTracks }
    val selected = visibleTracks.firstOrNull { it.id == selectedId } ?: visibleTracks.firstOrNull()
    var version by remember { mutableIntStateOf(0) }
    val channels = remember(version) {
        tracks.associate { track ->
            track.id to MixerChannel(
                prefs.getFloat("gain_${track.id}", 1f).coerceIn(0f, 2f),
                prefs.getBoolean("mute_${track.id}", false),
                prefs.getBoolean("solo_${track.id}", false),
            )
        }
    }
    var master by remember { mutableStateOf(MasterReading()) }
    LaunchedEffect(project.id) { while(true) { master=MasterMeters.read(project.id);kotlinx.coroutines.delay(100) } }
    var mixCursor by rememberSaveable(project.id){mutableLongStateOf(0L)}
    var listen by rememberSaveable { mutableStateOf(false) }
    val plan=remember(project.id,version){CompositionPlan.from(store.tracks(project.id),store.timeline(project.id))}
    val hasSolo = channels.any { (id, channel) -> id in activeTracks && channel.solo && !channel.mute }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspaceRail(Modifier.width(86.dp)) {
            WorkspaceAction(uiText(R.string.ui_215816bf4210), Modifier.fillMaxWidth(), icon = "audio", active = showAll) { showAll = true }
            WorkspaceAction(uiText(R.string.ui_fe145c1ceafa), Modifier.fillMaxWidth(), icon = "film", active = !showAll) { showAll = false }
        }
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight()) {
            WorkspaceHeading(uiText(R.string.ui_8c2f4e0e3b73), uiText(R.string.ui_99fcf5388b4b ,visibleTracks.size))
            WorkspaceDivider()
            if (visibleTracks.isEmpty()) {
                WorkspaceEmpty(uiText(R.string.ui_fc72fab68c3e))
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    visibleTracks.forEach { track ->
                        val (gain, mute, solo) = channels.getValue(track.id)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WorkspaceAction(track.name, Modifier.weight(1.35f),
                                icon = if (track.kind == "audio") "audio" else "film",
                                active = track.id == selected?.id) { selectedId = track.id }
                            WorkspaceProgress(gain / 2, Modifier.weight(.6f))
                            WorkspaceValue("${(gain * 100).roundToInt()}%", Modifier.width(36.dp))
                            WorkspaceAction("M", Modifier.width(32.dp), active = mute) {
                                prefs.edit().putBoolean("mute_${track.id}", !mute).apply()
                                version++
                            }
                            WorkspaceAction("S", Modifier.width(32.dp), active = solo) {
                                prefs.edit().putBoolean("solo_${track.id}", !solo).apply()
                                version++
                            }
                        }
                    }
                }
            }
        }
        WorkspacePanel(Modifier.weight(.55f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceHeading(uiText(R.string.ui_16be77660c5b))
            WorkspaceAction(uiText(R.string.ui_5e0e8272362e),Modifier.fillMaxWidth(),active=listen){listen=!listen}
            if(listen) ProjectMonitor(project,plan,mixCursor,null,Modifier.fillMaxWidth().height(100.dp),{mixCursor=it})
            WorkspaceProgress(master.peak,Modifier.fillMaxWidth())
            WorkspaceValue(if(master.peak>0) "%.1f dBFS%s".format(20*kotlin.math.log10(master.peak),if(master.limited)" · LIMIT" else "") else "−∞ dBFS")
            val masterGain=prefs.getFloat("master_gain",1f)
            WorkspaceSlider(uiText(R.string.ui_16be77660c5b), "${(masterGain*100).roundToInt()}%",masterGain,0f..2f,{
                prefs.edit().putFloat("master_gain",it).apply();version++
            })
            val limiter=prefs.getBoolean("master_limiter",true)
            WorkspaceAction(uiText(R.string.ui_840a1e3ecf91),Modifier.fillMaxWidth(),active=limiter){
                prefs.edit().putBoolean("master_limiter",!limiter).apply();version++
            }
            WorkspaceDivider()
            WorkspaceHeading(uiText(R.string.ui_3a272abaec45))
            if (selected != null) {
                key(selected.id) {
                    val (gain, muted, solo) = channels.getValue(selected.id)
                    WorkspaceText(selected.name, color = CinemaPalette.Text)
                    WorkspaceText(when {
                        selected.id !in activeTracks -> uiText(R.string.ui_37ad19b66f9c)
                        muted -> uiText(R.string.ui_fa0f39c2e201)
                        hasSolo && !solo -> uiText(R.string.ui_baebcdd0ba0f)
                        else -> uiText(R.string.ui_785215e40da1)
                    })
                    WorkspaceDivider()
                    WorkspaceSlider(uiText(R.string.ui_ef938962ea39), "${(gain * 100).roundToInt()}%", gain, 0f..2f, {
                        prefs.edit().putFloat("gain_${selected.id}", it).apply()
                        version++
                    })
                    WorkspaceAction(uiText(R.string.ui_1bda774601ca), Modifier.fillMaxWidth(), enabled = gain != 1f) {
                        prefs.edit().remove("gain_${selected.id}").apply()
                        version++
                    }
                }
            }
            WorkspaceDivider()
            WorkspaceText(uiText(R.string.ui_99cbb719b13c))
            WorkspaceText(uiText(R.string.ui_253262fe7c66))
        }
    }
}

@Composable
internal fun LaboratoryScreen(store:ProjectStore,project:Project) {
    val prefs=remember(project.id){StudioSettings.prefs(store.context,project.id)}
    val clips=remember(project.id){
        val tracks=store.tracks(project.id).filter {it.kind=="video"}.associateBy {it.id}
        store.timeline(project.id).mapNotNull {clip->tracks[clip.track]?.let {clip to it.name}}
    }
    var selected by rememberSaveable {mutableStateOf(clips.firstOrNull()?.first?.id)}
    val current=clips.firstOrNull {it.first.id==selected} ?: clips.firstOrNull()
    var lutError by remember {mutableStateOf("")}
    var lutVersion by remember {mutableIntStateOf(0)}
    val lutScope=rememberCoroutineScope()
    val lutPicker=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) {uri->
        val clip=current?.first
        if(uri!=null && clip!=null) lutScope.launch {
            runCatching {kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                val directory=java.io.File(store.context.filesDir,"projects/${project.id}/luts").apply {mkdirs()}
                val file=java.io.File(directory,"${java.util.UUID.randomUUID()}.cube")
                try {
                    store.context.contentResolver.openInputStream(uri).use {input->
                        requireNotNull(input);file.outputStream().use {output->
                            val buffer=ByteArray(16384);var total=0
                            while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=8_000_000){uiText(R.string.ui_f381d9071526)};output.write(buffer,0,n)}
                        }
                    }
                    readCubeLut(file)
                    store.setClipLut(clip.id,file.absolutePath)
                } catch(error:Exception){file.delete();throw error}
            }}.onSuccess {lutVersion++;lutError=""}.onFailure {lutError=it.message ?: uiText(R.string.ui_cf5aee0e8966)}
        }
    }
    val controls=listOf("exposure" to uiText(R.string.ui_096a08e15732),"contrast" to uiText(R.string.ui_a38ebf3ce57c),"shadows" to uiText(R.string.ui_6488b06aa213),
        "highlights" to uiText(R.string.ui_d70a2d4244ab),"temperature" to uiText(R.string.ui_8aa1d054af3f),"tint" to uiText(R.string.ui_c0af6f40b299),"saturation" to uiText(R.string.ui_704da8fc17d2))
    Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        WorkspacePanel(Modifier.width(125.dp).fillMaxHeight()) {
            WorkspaceHeading(uiText(R.string.ui_64a96a881dc8))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                clips.forEach {(clip,name)->
                    WorkspaceAction(name,Modifier.fillMaxWidth(),active=clip.id==current?.first?.id){selected=clip.id}
                    WorkspaceValue(cinemaTimeUs(clip.start))
                }
            }
        }
        if(current==null) WorkspaceEmpty(uiText(R.string.ui_bb4a0c3f2c36))
        else key(current.first.id) {
            val clip=current.first
            val values=remember {mutableStateMapOf<String,Float>().apply {
                CLIP_PARAMETER_DEFAULTS.forEach {(key,default)->put(key,prefs.getFloat("${key}_${clip.id}",default))}
            }}
            var proxyBusy by remember {mutableStateOf(false)}
            var proxyError by remember {mutableStateOf("")}
            var proxyEnabled by remember {mutableStateOf(prefs.getBoolean("proxy_enabled",false))}
            var before by remember {mutableStateOf(false)}
            val effects=remember(values.toMap(),before,lutVersion){if(before) emptyList() else colorEffectsFromValues(values.toMap())+
                prefs.getString("lut_${clip.id}",null)?.let {listOf(readCubeLut(java.io.File(it)))}.orEmpty()}
            WorkspacePanel(Modifier.weight(1f).fillMaxHeight()) {
                WorkspaceHeading(current.second,if(before)uiText(R.string.ui_4a38273155aa) else uiText(R.string.ui_d39f228868d1))
                ClipMonitor(MonitorSource(clip.path,clip.offset,clip.duration),Modifier.weight(1f).fillMaxWidth(),effects=effects)
            }
            WorkspacePanel(Modifier.weight(.65f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    WorkspaceAction(uiText(R.string.ui_4a38273155aa),Modifier.weight(1f),active=before){before=true}
                    WorkspaceAction(uiText(R.string.ui_d39f228868d1),Modifier.weight(1f),active=!before){before=false}
                }
                controls.forEach {(key,label)->
                    WorkspaceSlider(label,"%.2f".format(values.getValue(key)),values.getValue(key),
                        if(key=="exposure") -4f..4f else -1f..1f,{values[key]=it},temperature=key=="temperature",
                        onFinished={store.setClipParameters(clip.id,mapOf(key to values.getValue(key)))})
                }
                WorkspaceAction(uiText(R.string.ui_407f871778d3),Modifier.fillMaxWidth()){
                    val reset=(controls.map {it.first}+"brightness").associateWith {0f}
                    store.setClipParameters(clip.id,reset,updateLut=true)
                    lutVersion++
                    values.putAll(reset)
                }
                WorkspaceAction(if(proxyBusy)uiText(R.string.ui_4329fdc630f8) else uiText(R.string.ui_94398328dc41),Modifier.fillMaxWidth(),enabled=!proxyBusy) {
                    proxyBusy=true
                    lutScope.launch {
                        runCatching {createStudioProxy(store.context,clip.path)}
                            .onSuccess {file->
                                prefs.edit().putString(proxyKey(clip.path),file.absolutePath).putBoolean("proxy_enabled",true).apply()
                                proxyEnabled=true;proxyError=uiText(R.string.ui_d1035d2c6ebe)
                            }.onFailure {error->
                                if(error is kotlinx.coroutines.CancellationException)throw error
                                proxyError=error.message ?: uiText(R.string.ui_1a28bd444a00)
                            }
                        proxyBusy=false
                    }
                }
                WorkspaceAction(uiText(R.string.ui_6063fcb65fc1),Modifier.fillMaxWidth(),active=proxyEnabled){proxyEnabled=!proxyEnabled;prefs.edit().putBoolean("proxy_enabled",proxyEnabled).apply()}
                if(proxyError.isNotEmpty())WorkspaceText(proxyError)
                WorkspaceAction(uiText(R.string.ui_cf46af6fa866),Modifier.fillMaxWidth()){lutPicker.launch(arrayOf("*/*"))}
                WorkspaceAction(uiText(R.string.ui_7c14a439d052),Modifier.fillMaxWidth(),enabled=prefs.getString("lut_${clip.id}",null)!=null){store.setClipLut(clip.id,null);lutVersion++}
                if(lutError.isNotEmpty()) WorkspaceText(lutError,color=CinemaPalette.Danger)
                WorkspaceHeading(uiText(R.string.ui_a7c84518cd74))
                clips.filter {it.first.id!=clip.id}.forEach {(other,name)->
                    WorkspaceAction("$name · ${cinemaTimeUs(other.start)}",Modifier.fillMaxWidth()){
                        store.setClipParameters(other.id,(controls.map {it.first}+"brightness").associateWith {values.getValue(it)},
                            prefs.getString("lut_${clip.id}",null),updateLut=true)
                    }
                }
            }
        }
    }
}
