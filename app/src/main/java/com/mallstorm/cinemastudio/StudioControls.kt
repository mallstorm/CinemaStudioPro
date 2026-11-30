package com.mallstorm.cinemastudio

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Box
import kotlinx.coroutines.launch

private data class MixerChannel(val gain: Float, val mute: Boolean, val solo: Boolean)

@Composable
internal fun SoundScreen(store: ProjectStore, project: Project, switcher: @Composable () -> Unit) {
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
    var deckOpen by rememberSaveable { mutableStateOf(true) }
    var mixCursor by rememberSaveable(project.id){mutableLongStateOf(0L)}
    val plan=remember(project.id,version){CompositionPlan.from(store.tracks(project.id),store.timeline(project.id))}
    val hasSolo = channels.any { (id, channel) -> id in activeTracks && channel.solo && !channel.mute }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WorkspacePanel(Modifier.weight(1f).fillMaxWidth(), PaddingValues(6.dp)) {
            ProjectMonitor(project, plan, mixCursor, null, Modifier.weight(1f).fillMaxWidth(), side = {
                switcher()
                WorkspaceProgress(master.peak, Modifier.fillMaxWidth())
                WorkspaceValue(if (master.peak > 0) "%.1f dBFS%s".format(20 * kotlin.math.log10(master.peak),
                    if (master.limited) " · LIMIT" else "") else "−∞ dBFS", Modifier.align(Alignment.CenterHorizontally))
                val limiter = prefs.getBoolean("master_limiter", true)
                WorkspaceAction(uiText(R.string.ui_840a1e3ecf91), Modifier.fillMaxWidth(), active = limiter) {
                    prefs.edit().putBoolean("master_limiter", !limiter).apply(); version++
                }
            }) { mixCursor = it }
        }
        WorkspacePanel(Modifier.height(if (deckOpen) EDITOR_LOWER_PANEL + 22.dp else 36.dp).fillMaxWidth()
            .animateContentSize(), PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
            DeckHandle(uiText(R.string.deck_mixer), deckOpen, Modifier.fillMaxWidth()) { deckOpen = !deckOpen }
            if (deckOpen) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (visibleTracks.isEmpty()) {
                    Box(Modifier.weight(1f)) { WorkspaceEmpty(uiText(R.string.ui_fc72fab68c3e)) }
                } else {
                    Row(Modifier.weight(1f).fillMaxHeight().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        visibleTracks.forEach { track ->
                            val (gain, mute, solo) = channels.getValue(track.id)
                            MixerStrip(track.name, if (track.kind == "audio") "audio" else "film", gain,
                                track.id == selected?.id, mute, solo,
                                onSelect = { selectedId = track.id },
                                onGain = { prefs.edit().putFloat("gain_${track.id}", it).apply(); selectedId = track.id; version++ },
                                onMute = { prefs.edit().putBoolean("mute_${track.id}", !mute).apply(); version++ },
                                onSolo = { prefs.edit().putBoolean("solo_${track.id}", !solo).apply(); version++ })
                        }
                    }
                }
                Column(Modifier.width(220.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val masterGain = prefs.getFloat("master_gain", 1f)
                    WorkspaceSlider(uiText(R.string.ui_16be77660c5b), "${(masterGain * 100).roundToInt()}%", masterGain, 0f..2f, {
                        prefs.edit().putFloat("master_gain", it).apply(); version++
                    })
                    if (selected != null) key(selected.id) {
                        val (gain, muted, solo) = channels.getValue(selected.id)
                        WorkspaceSlider(selected.name, "${(gain * 100).roundToInt()}%", gain, 0f..2f, {
                            prefs.edit().putFloat("gain_${selected.id}", it).apply(); version++
                        })
                        WorkspaceText(when {
                            selected.id !in activeTracks -> uiText(R.string.ui_37ad19b66f9c)
                            muted -> uiText(R.string.ui_fa0f39c2e201)
                            hasSolo && !solo -> uiText(R.string.ui_baebcdd0ba0f)
                            else -> uiText(R.string.ui_785215e40da1)
                        })
                        WorkspaceAction(uiText(R.string.ui_1bda774601ca), Modifier.fillMaxWidth(), enabled = gain != 1f) {
                            prefs.edit().remove("gain_${selected.id}").apply(); version++
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        WorkspaceAction(uiText(R.string.ui_215816bf4210), Modifier.weight(1f), active = showAll) { showAll = true }
                        WorkspaceAction(uiText(R.string.ui_fe145c1ceafa), Modifier.weight(1f), active = !showAll) { showAll = false }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LaboratoryScreen(store:ProjectStore,project:Project,switcher:@Composable ()->Unit) {
    val prefs=remember(project.id){StudioSettings.prefs(store.context,project.id)}
    val clips=remember(project.id){
        val tracks=store.tracks(project.id).filter {it.kind=="video"}.associateBy {it.id}
        store.timeline(project.id).mapNotNull {clip->tracks[clip.track]?.let {clip to it.name}}
    }
    var selected by rememberSaveable {mutableStateOf(prefs.getString("color_clip",null) ?: clips.firstOrNull()?.first?.id)}
    // A clip chosen with "Filter" in the timeline wins over the one remembered by this screen.
    LaunchedEffect(Unit) {
        prefs.getString("color_clip",null)?.let {selected=it;prefs.edit().remove("color_clip").apply()}
    }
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
    var tab by rememberSaveable {mutableIntStateOf(0)}
    if(current==null) {
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(200.dp)) {switcher()}
            WorkspaceEmpty(uiText(R.string.ui_bb4a0c3f2c36))
        }
        return
    }
    key(current.first.id) {
        val clip=current.first
        val index=clips.indexOfFirst {it.first.id==clip.id}
        val values=remember {mutableStateMapOf<String,Float>().apply {
            CLIP_PARAMETER_DEFAULTS.forEach {(key,default)->put(key,prefs.getFloat("${key}_${clip.id}",default))}
        }}
        var proxyBusy by remember {mutableStateOf(false)}
        var proxyError by remember {mutableStateOf("")}
        var proxyEnabled by remember {mutableStateOf(prefs.getBoolean("proxy_enabled",false))}
        var before by remember {mutableStateOf(false)}
        val effects=remember(values.toMap(),before,lutVersion){if(before) emptyList() else colorEffectsFromValues(values.toMap())+
            prefs.getString("lut_${clip.id}",null)?.let {listOf(readCubeLut(java.io.File(it)))}.orEmpty()}
        val colorKeys=controls.map {it.first}+listOf("brightness","look","lookStrength")
        fun save(vararg keys:String) = store.setClipParameters(clip.id,keys.associateWith {values.getValue(it)})
        val thumbnails=rememberLookThumbnails(clip.path,clip.offset+clip.duration/2)
        var allLooks by remember {mutableStateOf(false)}
        var assistant by remember {mutableStateOf(false)}
        var position by remember {mutableLongStateOf(0L)}
        val active=StudioLook.from(values.getValue("look"))
        fun pick(look:StudioLook) {values["look"]=look.code.toFloat();before=false;save("look")}
        @Composable fun strength() {
            if(active!=StudioLook.NONE) WorkspaceSlider(uiText(R.string.look_strength),
                "${(values.getValue("lookStrength")*100).roundToInt()}%",values.getValue("lookStrength"),0f..1f,
                {values["lookStrength"]=it},onFinished={save("lookStrength")})
        }
        Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            WorkspacePanel(Modifier.width(216.dp).fillMaxHeight(),PaddingValues(6.dp)) {
                switcher()
                PanelTabs(listOf(uiText(R.string.color_tab_looks),uiText(R.string.color_tab_adjust),uiText(R.string.color_tab_more)),tab,true){tab=it}
                key(tab) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        when(tab) {
                            0->LookGrid(StudioLook.entries,3,active,thumbnails,::pick)
                            1->controls.forEach {(key,label)->
                                WorkspaceSlider(label,"%.2f".format(values.getValue(key)),values.getValue(key),
                                    if(key=="exposure") -4f..4f else -1f..1f,{values[key]=it},temperature=key=="temperature",
                                    onFinished={save(key)})
                            }
                            else->{
                                WorkspaceAction(uiText(R.string.ui_cf46af6fa866),Modifier.fillMaxWidth()){lutPicker.launch(arrayOf("*/*"))}
                                WorkspaceAction(uiText(R.string.ui_7c14a439d052),Modifier.fillMaxWidth(),enabled=prefs.getString("lut_${clip.id}",null)!=null){store.setClipLut(clip.id,null);lutVersion++}
                                if(lutError.isNotEmpty()) WorkspaceText(lutError,color=CinemaPalette.Danger)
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
                                if(clips.size>1) WorkspaceHeading(uiText(R.string.ui_a7c84518cd74))
                                clips.filter {it.first.id!=clip.id}.forEach {(other,name)->
                                    WorkspaceAction("$name · ${cinemaTimeUs(other.start)}",Modifier.fillMaxWidth()){
                                        store.setClipParameters(other.id,colorKeys.associateWith {values.getValue(it)},
                                            prefs.getString("lut_${clip.id}",null),updateLut=true)
                                    }
                                }
                            }
                        }
                    }
                }
                if(tab==0) {
                    strength()
                    WorkspaceAction(uiText(R.string.look_all),Modifier.fillMaxWidth(),icon="grid"){allLooks=true}
                }
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    WorkspaceAction(uiText(R.string.ai_color_short),Modifier.weight(1f),icon="sun"){assistant=true}
                    WorkspaceAction(uiText(R.string.ui_407f871778d3),Modifier.weight(1f)){
                        val reset=colorKeys.associateWith {CLIP_PARAMETER_DEFAULTS.getValue(it)}
                        store.setClipParameters(clip.id,reset,updateLut=true)
                        lutVersion++
                        values.putAll(reset)
                    }
                }
            }
            WorkspacePanel(Modifier.weight(1f).fillMaxHeight(),PaddingValues(6.dp)) {
                ClipMonitor(MonitorSource(clip.path,clip.offset,clip.duration),Modifier.weight(1f).fillMaxWidth(),effects=effects,graded=true,
                    onPosition={position=it.coerceIn(0L,clip.duration)},bar={
                    WorkspaceAction("‹",enabled=index>0){selected=clips[index-1].first.id}
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                        WorkspaceText("${index+1}/${clips.size} · ${current.second}",color=CinemaPalette.Text,maxLines=1)
                        WorkspaceValue(cinemaTimeUs(clip.start+position),color=CinemaPalette.Accent)
                    }
                    WorkspaceAction("›",enabled=index<clips.lastIndex){selected=clips[index+1].first.id}
                    WorkspaceAction(uiText(R.string.ui_4a38273155aa),Modifier.width(66.dp),active=before){before=true}
                    WorkspaceAction(uiText(R.string.ui_d39f228868d1),Modifier.width(66.dp),active=!before){before=false}
                })
            }
        }
        if(allLooks) StudioDrawer(uiText(R.string.look_all),{allLooks=false},side=DrawerSide.LEFT,width=430.dp,dim=false,
            footer={strength()}) {
            LOOK_GROUPS.forEach {(title,looks)->
                WorkspaceHeading(uiText(title))
                LookGrid(looks,5,active,thumbnails,::pick)
            }
        }
        if(assistant) AiColorDrawer(clip.path,clip.offset+clip.duration/2,onApply={proposal->
            val changed=proposal.parameters()
            values.putAll(changed);before=false
            store.setClipParameters(clip.id,changed)
        }) {assistant=false}
        }
    }
}

@Composable
internal fun SoundDrawer(store: ProjectStore, project: Project, onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(project.id) { StudioSettings.prefs(context, project.id) }
    val tracks = remember(project.id) { store.tracks(project.id).filter { it.kind == "audio" || it.kind == "video" } }
    var version by remember { mutableIntStateOf(0) }
    StudioDrawer(uiText(R.string.drawer_sound), onClose, side = DrawerSide.LEFT, width = 290.dp, dim = false) {
        key(version) {
            val master = remember { mutableFloatStateOf(prefs.getFloat("master_gain", 1f)) }
            WorkspaceSlider(uiText(R.string.ui_16be77660c5b), "${(master.floatValue * 100).roundToInt()}%",
                master.floatValue, 0f..2f, { master.floatValue = it },
                onFinished = { prefs.edit().putFloat("master_gain", master.floatValue).apply() })
            val limiter = prefs.getBoolean("master_limiter", true)
            WorkspaceAction(uiText(R.string.ui_840a1e3ecf91), Modifier.fillMaxWidth(), active = limiter) {
                prefs.edit().putBoolean("master_limiter", !limiter).commit(); version++
            }
            tracks.forEach { track ->
                val gain = remember(track.id) { mutableFloatStateOf(prefs.getFloat("gain_${track.id}", 1f).coerceIn(0f, 2f)) }
                val muted = prefs.getBoolean("mute_${track.id}", false)
                WorkspaceDivider()
                WorkspaceSlider(track.name, "${(gain.floatValue * 100).roundToInt()}%", gain.floatValue, 0f..2f,
                    { gain.floatValue = it }, onFinished = { prefs.edit().putFloat("gain_${track.id}", gain.floatValue).apply() })
                WorkspaceAction(uiText(if (muted) R.string.sound_muted else R.string.sound_mute), Modifier.fillMaxWidth(),
                    icon = "audio", active = muted) {
                    prefs.edit().putBoolean("mute_${track.id}", !muted).commit(); version++
                }
            }
        }
    }
}
