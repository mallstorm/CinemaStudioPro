package com.mallstorm.cinemastudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun ProjectSettingsDialog(store:ProjectStore,project:Project,dismiss:()->Unit,changed:()->Unit) {
    var mode by remember {mutableStateOf(project.mode)}
    var scenes by remember {mutableStateOf(store.scenes(project.id))}
    var name by remember {mutableStateOf("")}
    AlertDialog(onDismissRequest=dismiss,title={Text(uiText(R.string.ui_cb8231498560))},text={
        Column(Modifier.heightIn(max=280.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                listOf("Фильм","Шоу").forEach {value->WorkspaceAction(projectModeLabel(value),Modifier.weight(1f),active=mode==value){
                    store.setProjectMode(project.id,value);mode=value;changed()
                }}
            }
            WorkspaceHeading(if(mode=="Фильм")uiText(R.string.ui_2a7fbe458460) else uiText(R.string.ui_5b6830c6a325))
            scenes.forEach {WorkspaceText("${it.position+1}. ${it.name}")}
            WorkspaceField(name,uiText(R.string.ui_0918b4ba9268),{name=it},Modifier.fillMaxWidth())
            WorkspaceAction(uiText(R.string.ui_71038c53bbc4),enabled=name.isNotBlank()){
                store.addScene(project.id,name);name="";scenes=store.scenes(project.id)
            }
        }
    },confirmButton={WorkspaceAction(uiText(R.string.ui_ef05d57959cf),onClick=dismiss)})
}

internal fun ProjectStore.createTitle(project:String,text:String,lowerThird:Boolean,start:Long,duration:Long,existing:ProjectStore.TimelineClip?=null):String {
    require(text.isNotBlank() && start>=0 && duration>0 && duration<Long.MAX_VALUE-start)
    val settings=StudioSettings.prefs(context,project)
    val frame=CanvasFormat.from(settings.getString("export_canvas",null)).size(1080)
    val bitmap=Bitmap.createBitmap(frame.width,frame.height,Bitmap.Config.ARGB_8888)
    val file=newTake(project).let {java.io.File(it.parentFile,it.nameWithoutExtension+".png")}
    try {
        val canvas=Canvas(bitmap)
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE;textSize=frame.height*.06f;typeface=Typeface.create("sans-serif",Typeface.BOLD)}
        val width=(frame.width*.86f).toInt()
        val layout=StaticLayout.Builder.obtain(text,0,text.length,paint,width)
            .setAlignment(if(lowerThird) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false).build()
        val x=(frame.width-width)/2f
        val y=if(lowerThird) (frame.height*.85f-layout.height).coerceAtLeast(0f) else (frame.height-layout.height)/2f
        if(lowerThird) canvas.drawRoundRect(x-24,y-18,x+width+24,y+layout.height+18,12f,12f,Paint().apply {color=0xB0000000.toInt()})
        canvas.save();canvas.translate(x,y);layout.draw(canvas);canvas.restore()
        file.outputStream().use {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
    } finally {bitmap.recycle()}
    val source=try {register(project,file,null,"graphic")} catch(error:Exception){file.delete();throw error}
    return requireNotNull(projectCommand(project,existing?.id) {
        var track=if(existing==null)tracks(project).firstOrNull {it.kind=="graphic" && !it.locked}
            else tracks(project).firstOrNull {it.id==existing.track && it.kind=="graphic" && !it.locked}
        require(existing==null || track!=null){uiText(R.string.ui_dafc01be7be0)}
        if(track==null){addTrack(project,uiText(R.string.ui_e9ad7f02064e),"graphic");track=tracks(project).last {it.kind=="graphic" && !it.locked}}
        execSQL("UPDATE source SET duration=? WHERE id=?",arrayOf(duration,source.id))
        require(intervalIsFree(track.id,start,duration,existing?.id.orEmpty())){uiText(R.string.ui_e7e99116ee2b)}
        if(existing==null)execSQL("INSERT INTO clip(id,source,track,start,duration) VALUES(?,?,?,?,?)",arrayOf(source.id,source.id,track.id,start,duration))
        else execSQL("UPDATE clip SET source=?,start=?,duration=?,offset=0,fadeIn=MIN(fadeIn,?),fadeOut=MIN(fadeOut,?) WHERE id=?",
            arrayOf(source.id,start,duration,duration,duration,existing.id))
        saveTakeInfo(source.id,TakeInfo(metadata=JSONObject().put("type","title").put("text",text).put("lowerThird",lowerThird).toString()))
        existing?.id ?: source.id
    })
}

@Composable
internal fun TitleDialog(store:ProjectStore,project:Project,cursor:Long,existing:ProjectStore.TimelineClip?,dismiss:()->Unit,saved:(String)->Unit) {
    val metadata=remember {existing?.let {org.json.JSONObject(store.takeInfo(it.source).metadata)}}
    var text by remember {mutableStateOf(metadata?.optString("text").orEmpty())}
    var duration by remember {mutableStateOf(existing?.let {"%.3f".format(java.util.Locale.US,it.duration/1_000_000.0)} ?: "5")}
    var lowerThird by remember {mutableStateOf(metadata?.optBoolean("lowerThird") ?: (project.mode=="Шоу"))}
    var error by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    AlertDialog(onDismissRequest={if(!busy)dismiss()},title={Text(uiText(R.string.ui_ad8392eff928))},text={
        Column(Modifier.heightIn(max=260.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            WorkspaceField(text,uiText(R.string.ui_3091aca226ef),{text=it},Modifier.fillMaxWidth(),singleLine=false)
            WorkspaceField(duration,uiText(R.string.ui_9073a2bab01c),{duration=it},Modifier.fillMaxWidth())
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                WorkspaceAction(uiText(R.string.ui_7a72a766f2d7),active=!lowerThird){lowerThird=false}
                WorkspaceAction(uiText(R.string.ui_6698457016ed),active=lowerThird){lowerThird=true}
            }
            WorkspaceText(uiText(R.string.ui_15f4743dd3d8 ,cinemaTimeUs(cursor)))
            if(error.isNotEmpty()) WorkspaceText(error,color=CinemaPalette.Danger)
        }
    },confirmButton={WorkspaceAction(if(busy)uiText(R.string.ui_da55d0e18ecd) else uiText(R.string.ui_71038c53bbc4),enabled=!busy&&text.isNotBlank()){
        val length=parseTimelineSeconds(duration)
        if(length==null || length<=0) error=uiText(R.string.ui_24485fa6cbfc)
        else {busy=true;scope.launch {
            runCatching {withContext(Dispatchers.IO){store.createTitle(project.id,text,lowerThird,existing?.start ?: cursor,length,existing)}}
                .onSuccess(saved).onFailure {error=it.message ?: uiText(R.string.ui_1dcb35f828d1)}
            busy=false
        }}
    }},dismissButton={WorkspaceAction(uiText(R.string.ui_8fbe9b75cbdf),enabled=!busy,onClick=dismiss)})
}
