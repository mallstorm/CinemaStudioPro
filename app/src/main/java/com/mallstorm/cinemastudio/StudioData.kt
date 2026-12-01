package com.mallstorm.cinemastudio

import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject
import java.util.UUID

internal fun createStudioFeatures(db:SupportSQLiteDatabase) {
    db.execSQL("ALTER TABLE track ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
    db.execSQL("ALTER TABLE track ADD COLUMN sortIndex INTEGER NOT NULL DEFAULT 0")
    db.execSQL("ALTER TABLE pending_take ADD COLUMN info TEXT NOT NULL DEFAULT '{}'")
    db.execSQL("CREATE TABLE scene(id TEXT PRIMARY KEY,project TEXT NOT NULL,name TEXT NOT NULL,position INTEGER NOT NULL)")
    db.execSQL("CREATE TABLE take_info(source TEXT PRIMARY KEY,scene TEXT NOT NULL DEFAULT '',number INTEGER NOT NULL DEFAULT 1,good INTEGER NOT NULL DEFAULT 0,metadata TEXT NOT NULL DEFAULT '{}')")
    db.execSQL("CREATE TABLE studio_setting(project TEXT NOT NULL,name TEXT NOT NULL,type TEXT NOT NULL,value TEXT NOT NULL,PRIMARY KEY(project,name))")
    db.execSQL("CREATE TABLE export_job(id TEXT PRIMARY KEY,project TEXT NOT NULL,state TEXT NOT NULL,path TEXT NOT NULL,created INTEGER NOT NULL)")
}

internal data class StudioScene(val id:String,val name:String,val position:Int)
internal data class TakeInfo(val scene:String="",val number:Int=1,val good:Boolean=false,val metadata:String="{}")
internal data class FrameRate(val numerator:Int,val denominator:Int=1) {
    init {require(numerator>0 && denominator>0)}
    val value get()=numerator.toDouble()/denominator
    fun frameUs(frame:Long)=Math.multiplyExact(frame,1_000_000L*denominator)/numerator
    fun frameAt(us:Long)=Math.multiplyExact(us,numerator.toLong())/(1_000_000L*denominator)
    fun adjacentFrame(us:Long,direction:Int):Long = frameUs((frameAt(Math.addExact(us,frameUs(1)/2))+direction).coerceAtLeast(0))
}
internal fun ProjectStore.scenes(project:String):List<StudioScene> =
    readableDatabase.rawQuery("SELECT id,name,position FROM scene WHERE project=? ORDER BY position,rowid",arrayOf(project)).use {rows->
        buildList {while(rows.moveToNext()) add(StudioScene(rows.getString(0),rows.getString(1),rows.getInt(2)))}
    }
internal fun ProjectStore.addScene(project:String,name:String):StudioScene {
    require(name.isNotBlank())
    return StudioScene(UUID.randomUUID().toString(),name.trim(),scenes(project).size).also {
        writableDatabase.execSQL("INSERT INTO scene VALUES(?,?,?,?)",arrayOf(it.id,project,it.name,it.position))
    }
}
internal fun ProjectStore.setProjectMode(project:String,mode:String) {
    require(mode in listOf("Фильм","Шоу"))
    writableDatabase.execSQL("UPDATE project SET mode=? WHERE id=?",arrayOf(mode,project))
}
internal fun ProjectStore.takeInfo(id:String):TakeInfo =
    readableDatabase.rawQuery("SELECT scene,number,good,metadata FROM take_info WHERE source=?",arrayOf(id)).use {
        if(it.moveToFirst()) TakeInfo(it.getString(0),it.getInt(1),it.getInt(2)!=0,it.getString(3)) else TakeInfo()
    }
internal fun ProjectStore.saveTakeInfo(id:String,info:TakeInfo) {
    require(info.number>0);JSONObject(info.metadata)
    writableDatabase.execSQL("INSERT OR REPLACE INTO take_info VALUES(?,?,?,?,?)",
        arrayOf(id,info.scene,info.number,if(info.good)1 else 0,info.metadata))
}
internal fun ProjectStore.moveTrack(project:String,id:String,delta:Int)=writableDatabase.writeTransaction {
    val all=tracks(project).toMutableList()
    val from=all.indexOfFirst {it.id==id}
    require(from>=0 && !all[from].locked)
    val to=(from+delta).coerceIn(0,all.lastIndex)
    all.add(to,all.removeAt(from))
    all.forEachIndexed {index,track->execSQL("UPDATE track SET sortIndex=? WHERE id=?",arrayOf(index,track.id))}
}
internal fun ProjectStore.hideTrack(id:String,hidden:Boolean) {
    writableDatabase.execSQL("UPDATE track SET hidden=? WHERE id=? AND kind IN ('video','graphic')",arrayOf(if(hidden)1 else 0,id))
}
private fun ProjectStore.snapEdges(project:String,cursor:Long,except:String?):List<Long> {
    val clips=timeline(project)
    val link=clips.firstOrNull {it.id==except}?.linkGroup
    return clips.filter {it.id!=except && (link==null || it.linkGroup!=link)}.flatMap {listOf(it.start,it.start+it.duration)}+
        cursor+markers(project).map {it.timeUs}
}
internal fun ProjectStore.snapTime(project:String,time:Long,cursor:Long,except:String?,tolerance:Long):Long =
    snapEdges(project,cursor,except).minByOrNull {kotlin.math.abs(it-time)}?.takeIf {kotlin.math.abs(it-time)<=tolerance} ?: time

internal fun ProjectStore.closeGap(project:String,cursor:Long):Long {
    var result=cursor
    projectCommand(project,null) {
        val clips=timeline(project)
        require(clips.none {it.start<cursor && it.start+it.duration>cursor}){uiText(R.string.ui_a03827138c5b)}
        val previous=clips.filter {it.start+it.duration<=cursor}.maxOfOrNull {it.start+it.duration} ?: 0L
        val next=clips.filter {it.start>=cursor}.minOfOrNull {it.start} ?: error(uiText(R.string.ui_1e117db68984))
        require(next>previous){uiText(R.string.ui_2588f91e07b5)}
        val locked=tracks(project).filter {it.locked}.map {it.id}.toSet()
        require(clips.none {it.start>=next && it.track in locked}){uiText(R.string.ui_b6ef0ac950ab)}
        execSQL("UPDATE clip SET start=start-? WHERE start>=? AND track IN (SELECT id FROM track WHERE project=?)",
            arrayOf(next-previous,next,project))
        result=previous
        null
    }
    return result
}

internal fun ProjectStore.snapPlacement(project:String,start:Long,duration:Long,cursor:Long,except:String?,tolerance:Long):Long {
    val end=Math.addExact(start,duration)
    val delta=snapEdges(project,cursor,except).flatMap {listOf(it-start,it-end)}
        .filter {start+it>=0 && kotlin.math.abs(it)<=tolerance}.minByOrNull {kotlin.math.abs(it)}
    return start+(delta ?: 0L)
}
