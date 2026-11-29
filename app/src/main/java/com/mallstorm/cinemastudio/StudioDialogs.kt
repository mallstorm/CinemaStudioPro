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
    AlertDialog(onDismissRequest=dismiss,title={Text("Проект и сцены")},text={
        Column(Modifier.heightIn(max=280.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                listOf("Фильм","Шоу").forEach {value->WorkspaceAction(value,Modifier.weight(1f),active=mode==value){
                    store.setProjectMode(project.id,value);mode=value;changed()
                }}
            }
            WorkspaceHeading(if(mode=="Фильм")"Сцены" else "Сегменты выпуска")
            scenes.forEach {WorkspaceText("${it.position+1}. ${it.name}")}
            WorkspaceField(name,"Название",{name=it},Modifier.fillMaxWidth())
            WorkspaceAction("Добавить",enabled=name.isNotBlank()){
                store.addScene(project.id,name);name="";scenes=store.scenes(project.id)
            }
        }
    },confirmButton={WorkspaceAction("Готово",onClick=dismiss)})
}

internal fun ProjectStore.createTitle(project:String,text:String,lowerThird:Boolean,start:Long,duration:Long):String {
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
    return requireNotNull(projectCommand(project,null) {
        var track=tracks(project).firstOrNull {it.kind=="graphic" && !it.locked}
        if(track==null){addTrack(project,"Титры","graphic");track=tracks(project).last {it.kind=="graphic" && !it.locked}}
        execSQL("UPDATE source SET duration=? WHERE id=?",arrayOf(duration,source.id))
        require(intervalIsFree(track.id,start,duration)){"Интервал титров занят"}
        execSQL("INSERT INTO clip(id,source,track,start,duration) VALUES(?,?,?,?,?)",arrayOf(source.id,source.id,track.id,start,duration))
        saveTakeInfo(source.id,TakeInfo(metadata=JSONObject().put("type","title").put("text",text).put("lowerThird",lowerThird).toString()))
        source.id
    })
}

@Composable
internal fun TitleDialog(store:ProjectStore,project:Project,cursor:Long,dismiss:()->Unit,saved:(String)->Unit) {
    var text by remember {mutableStateOf("")}
    var duration by remember {mutableStateOf("5")}
    var lowerThird by remember {mutableStateOf(project.mode=="Шоу")}
    var error by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    AlertDialog(onDismissRequest={if(!busy)dismiss()},title={Text("Титр или плашка")},text={
        Column(Modifier.heightIn(max=260.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            WorkspaceField(text,"Текст",{text=it},Modifier.fillMaxWidth(),singleLine=false)
            WorkspaceField(duration,"Длительность, с",{duration=it},Modifier.fillMaxWidth())
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                WorkspaceAction("Титр",active=!lowerThird){lowerThird=false}
                WorkspaceAction("Нижняя плашка",active=lowerThird){lowerThird=true}
            }
            WorkspaceText("Позиция ${cinemaTimeUs(cursor)}")
            if(error.isNotEmpty()) WorkspaceText(error,color=CinemaPalette.Danger)
        }
    },confirmButton={WorkspaceAction(if(busy)"Создание…" else "Добавить",enabled=!busy&&text.isNotBlank()){
        val length=parseTimelineSeconds(duration)
        if(length==null || length<=0) error="Введите положительную длительность"
        else {busy=true;scope.launch {
            runCatching {withContext(Dispatchers.IO){store.createTitle(project.id,text,lowerThird,cursor,length)}}
                .onSuccess(saved).onFailure {error=it.message ?: "Ошибка титра"}
            busy=false
        }}
    }},dismissButton={WorkspaceAction("Отмена",enabled=!busy,onClick=dismiss)})
}
