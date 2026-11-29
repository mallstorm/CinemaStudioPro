package com.mallstorm.cinemastudio

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

private val voiceScope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
internal class VoiceoverSession(private val store:ProjectStore,private val project:Project,private val cursor:Long,
    private val result:(Result<String>)->Unit) {
    private val running=AtomicBoolean(false)
    @Volatile var level=0f;private set
    @Volatile var elapsedUs=0L;private set
    @android.annotation.SuppressLint("MissingPermission")
    fun start() {
        check(running.compareAndSet(false,true))
        voiceScope.launch {
            var recorder:AudioRecord?=null
            val file=store.newTake(project.id).let {File(it.parentFile,it.nameWithoutExtension+".wav")}
            PcmSessions.active.add(file.nameWithoutExtension)
            var reservation:PendingPcm?=null
            val outcome=runCatching {
                reservation=store.reservePcm(project.id,file,cursor)
                val minimum=AudioRecord.getMinBufferSize(48000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
                require(minimum>0){uiText(R.string.ui_bfbd33f6568e)}
                require(file.parentFile!!.usableSpace>128L*1024*1024){uiText(R.string.ui_ea9a7d58ba19)}
                val audio=AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(48000).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()).setBufferSizeInBytes(maxOf(minimum,9600)).build()
                recorder=audio
                check(audio.state==AudioRecord.STATE_INITIALIZED){uiText(R.string.ui_ab048b730be1)}
                RandomAccessFile(file,"rw").use {output->
                    output.write(ByteArray(44));audio.startRecording()
                    check(audio.recordingState==AudioRecord.RECORDSTATE_RECORDING){uiText(R.string.ui_5cdb5dd21f7a)}
                    val samples=ShortArray(2400);val bytes=ByteBuffer.allocate(samples.size*2).order(ByteOrder.LITTLE_ENDIAN)
                    var count=0L
                    while(running.get()) {
                        val n=audio.read(samples,0,samples.size)
                        if(n>0 && count+n.toLong()*2>Int.MAX_VALUE-44L){running.set(false);break}
                        check(n>0){uiText(R.string.ui_06e3741850be ,n)}
                        bytes.clear();var peak=0f
                        repeat(n){bytes.putShort(samples[it]);peak=maxOf(peak,abs(samples[it]/32768f))}
                        output.write(bytes.array(),0,n*2);count+=n*2;level=peak;elapsedUs=count*1_000_000/96000
                        if(file.parentFile!!.usableSpace<64L*1024*1024 || count>=2_000_000_000L)running.set(false)
                    }
                    audio.stop()
                    require(count>9600){uiText(R.string.ui_7534fa66f712)}
                }
                store.finishPcm(requireNotNull(reservation))
            }
            recorder?.let {runCatching {it.stop()};runCatching {it.release()}}
            if(outcome.isFailure && file.length()<=9644) {
                file.delete()
                runCatching {store.writableDatabase.execSQL("DELETE FROM pending_pcm WHERE id=?",arrayOf(file.nameWithoutExtension))}
            }
            PcmSessions.active.remove(file.nameWithoutExtension)
            running.set(false);level=0f
            withContext(Dispatchers.Main){result(outcome)}
        }
    }
    fun stop(){running.set(false)}
}

@Composable
internal fun VoiceoverDialog(store:ProjectStore,project:Project,cursor:Long,dismiss:()->Unit,saved:(String)->Unit) {
    var session by remember {mutableStateOf<VoiceoverSession?>(null)}
    var stopping by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf("")}
    var level by remember {mutableFloatStateOf(0f)}
    var elapsed by remember {mutableLongStateOf(0)}
    var mounted by remember {mutableStateOf(true)}
    fun begin() {
        message=""
        val recording=VoiceoverSession(store,project,cursor) {result->
            if(mounted){session=null;stopping=false;result.onSuccess(saved).onFailure {message=it.message ?: uiText(R.string.ui_c21ba8d4157d)}}
        }
        session=recording
        recording.start()
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)begin()else message=uiText(R.string.ui_1c03ef420d59)}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver {_,event->if(event==Lifecycle.Event.ON_STOP){session?.stop();stopping=session!=null}}
        lifecycle.addObserver(observer)
        onDispose {mounted=false;session?.stop();lifecycle.removeObserver(observer)}
    }
    LaunchedEffect(session){while(session!=null){level=session?.level ?: 0f;elapsed=session?.elapsedUs ?: 0;kotlinx.coroutines.delay(70)}}
    AlertDialog(onDismissRequest={if(session==null)dismiss()},title={Text(uiText(R.string.ui_2a5a360bba66))},text={
        Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
            WorkspaceText(uiText(R.string.ui_5c4d8bf2fcca ,cinemaTimeUs(cursor)))
            WorkspaceValue(cinemaTimeUs(elapsed));WorkspaceProgress(level,Modifier.fillMaxWidth())
            WorkspaceText(uiText(R.string.ui_55af0345647f))
            if(message.isNotEmpty())WorkspaceText(message,color=CinemaPalette.Danger)
        }
    },confirmButton={WorkspaceAction(if(session==null)uiText(R.string.ui_2b5ecd9aec09) else if(stopping)uiText(R.string.ui_bd97450c8556) else uiText(R.string.ui_44e56520e6c7),enabled=!stopping){
        if(session!=null){stopping=true;session?.stop()}
        else if(ContextCompat.checkSelfPermission(store.context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)begin()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }},dismissButton={WorkspaceAction(uiText(R.string.ui_a7a4033657e8),enabled=session==null,onClick=dismiss)})
}
