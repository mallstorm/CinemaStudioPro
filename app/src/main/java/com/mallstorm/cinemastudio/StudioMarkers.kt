package com.mallstorm.cinemastudio

import android.database.sqlite.SQLiteDatabase
import java.util.UUID
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal fun createMarkers(db:SQLiteDatabase){db.execSQL("CREATE TABLE marker(id TEXT PRIMARY KEY,project TEXT NOT NULL,timeUs INTEGER NOT NULL,name TEXT NOT NULL)")}
internal data class StudioMarker(val id:String,val timeUs:Long,val name:String)
internal fun ProjectStore.markers(project:String):List<StudioMarker> = readableDatabase.rawQuery("SELECT id,timeUs,name FROM marker WHERE project=? ORDER BY timeUs,rowid",arrayOf(project)).use {rows->buildList {
    while(rows.moveToNext())add(StudioMarker(rows.getString(0),rows.getLong(1),rows.getString(2)))
}}
internal fun ProjectStore.addMarker(project:String,time:Long,name:String) {
    require(time>=0 && name.isNotBlank())
    writableDatabase.execSQL("INSERT INTO marker VALUES(?,?,?,?)",arrayOf(UUID.randomUUID().toString(),project,time,name.trim()))
}
internal fun ProjectStore.deleteMarker(id:String){writableDatabase.execSQL("DELETE FROM marker WHERE id=?",arrayOf(id))}
@Composable
internal fun MarkerDialog(store:ProjectStore,project:Project,cursor:Long,dismiss:()->Unit,seek:(Long)->Unit,changed:()->Unit) {
    var markers by remember {mutableStateOf(store.markers(project.id))}
    var name by remember {mutableStateOf("")}
    AlertDialog(onDismissRequest=dismiss,title={Text(uiText(R.string.ui_c8bb583b5ce7))},text={
        Column(Modifier.heightIn(max=260.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            markers.forEach {marker->Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                WorkspaceAction("${cinemaTimeUs(marker.timeUs)} · ${marker.name}",Modifier.weight(1f)){seek(marker.timeUs);dismiss()}
                WorkspaceAction("×"){store.deleteMarker(marker.id);markers=store.markers(project.id);changed()}
            }}
            WorkspaceField(name,uiText(R.string.ui_97f8c3c40343),{name=it},Modifier.fillMaxWidth())
            WorkspaceValue(cinemaTimeUs(cursor))
            WorkspaceAction(uiText(R.string.ui_e3c43d7f2397),enabled=name.isNotBlank()){
                store.addMarker(project.id,cursor,name);name="";markers=store.markers(project.id);changed()
            }
        }
    },confirmButton={WorkspaceAction(uiText(R.string.ui_ef05d57959cf),onClick=dismiss)})
}
