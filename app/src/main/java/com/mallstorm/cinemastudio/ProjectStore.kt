package com.mallstorm.cinemastudio

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ContentValues
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.util.UUID

data class Project(val id:String,val name:String,val mode:String)
data class Take(val id:String,val path:String,val durationUs:Long)
class ProjectStore(private val context:Context):SQLiteOpenHelper(context,"studio.db",null,2) {
 override fun onCreate(db:SQLiteDatabase) {
  db.execSQL("CREATE TABLE project(id TEXT PRIMARY KEY,name TEXT NOT NULL,mode TEXT NOT NULL)")
  db.execSQL("CREATE TABLE track(id TEXT PRIMARY KEY,project TEXT NOT NULL,name TEXT NOT NULL,kind TEXT NOT NULL,locked INTEGER NOT NULL DEFAULT 0)")
  db.execSQL("CREATE TABLE source(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,duration INTEGER NOT NULL)")
  db.execSQL("CREATE TABLE clip(id TEXT PRIMARY KEY,source TEXT NOT NULL,track TEXT NOT NULL,start INTEGER NOT NULL,duration INTEGER NOT NULL,offset INTEGER NOT NULL DEFAULT 0)")
 }
 override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) { if(oldVersion==1 && newVersion==2) db.execSQL("ALTER TABLE clip ADD COLUMN offset INTEGER NOT NULL DEFAULT 0") else error("Migration required") }
 fun create(name:String,mode:String):Project {
  require(name.isNotBlank())
  require(mode in listOf("Фильм","Шоу"))
  val p=Project(UUID.randomUUID().toString(),name.trim(),mode)
  val db=writableDatabase
  db.beginTransaction()
  try {
   db.execSQL("INSERT INTO project VALUES(?,?,?)",arrayOf(p.id,p.name,p.mode))
   val names=if(mode=="Фильм") listOf("Основной план","Перебивки","Титры","Звук камеры","Диалоги","Музыка","Шумы") else listOf("Ведущий","Вставки","Графика","Звук камеры","Голос","Музыка","Эффекты")
   names.forEachIndexed { i,n -> db.execSQL("INSERT INTO track(id,project,name,kind) VALUES(?,?,?,?)",arrayOf(UUID.randomUUID().toString(),p.id,n,if(i<2)"video" else if(i==2)"graphic" else "audio")) }
   db.setTransactionSuccessful()
  } finally { db.endTransaction() }
  return p
 }
 fun projects():List<Project> = readableDatabase.rawQuery("SELECT id,name,mode FROM project ORDER BY rowid DESC",null).use { c -> buildList { while(c.moveToNext()) add(Project(c.getString(0),c.getString(1),c.getString(2))) } }
 fun takes(project:String):List<Take> = readableDatabase.rawQuery("SELECT id,path,duration FROM source WHERE project=? ORDER BY rowid DESC",arrayOf(project)).use { c -> buildList { while(c.moveToNext()) add(Take(c.getString(0),c.getString(1),c.getLong(2))) } }
 fun videoTracks(project:String):List<Pair<String,String>> = readableDatabase.rawQuery("SELECT id,name FROM track WHERE project=? AND kind='video' AND locked=0 ORDER BY rowid",arrayOf(project)).use { c -> buildList { while(c.moveToNext()) add(c.getString(0) to c.getString(1)) } }
 fun newTake(project:String):File = File(context.filesDir,"projects/$project").apply { mkdirs() }.resolve(UUID.randomUUID().toString()+".mp4")
 fun register(project:String,file:File,track:String?,kind:String="video"):Take {
  val extractor=MediaExtractor()
  val duration=try {
   extractor.setDataSource(file.absolutePath)
   (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }.filter { it.getString(MediaFormat.KEY_MIME)?.startsWith(kind+"/")==true }.maxOfOrNull { if(it.containsKey(MediaFormat.KEY_DURATION)) it.getLong(MediaFormat.KEY_DURATION) else 0L } ?: 0L
  } finally { extractor.release() }
  require(duration>0) { "Нет читаемого медиапотока" }
  val id=file.nameWithoutExtension
  val db=writableDatabase
  db.beginTransaction()
  try {
   val values=ContentValues().apply { put("id",id);put("project",project);put("path",file.absolutePath);put("duration",duration) }
   val inserted=db.insertWithOnConflict("source",null,values,SQLiteDatabase.CONFLICT_IGNORE)
   if(inserted!=-1L && track!=null) {
    val valid=db.rawQuery("SELECT id FROM track WHERE id=? AND project=? AND kind=? AND locked=0",arrayOf(track,project,kind)).use { it.moveToFirst() }
    if(valid) {
     val end=db.rawQuery("SELECT COALESCE(MAX(start+duration),0) FROM clip WHERE track=?",arrayOf(track)).use { it.moveToFirst();it.getLong(0) }
     db.execSQL("INSERT INTO clip(id,source,track,start,duration) VALUES(?,?,?,?,?)",arrayOf(id,id,track,end,duration))
    }
   }
   db.setTransactionSuccessful()
  } finally { db.endTransaction() }
  return Take(id,file.absolutePath,duration)
 }

 data class TimelineClip(val id:String,val source:String,val track:String,val start:Long,val duration:Long,val offset:Long,val path:String)
 data class Track(val id:String,val name:String,val kind:String,val locked:Boolean)
 fun tracks(project:String):List<Track> = readableDatabase.rawQuery("SELECT id,name,kind,locked FROM track WHERE project=? ORDER BY rowid",arrayOf(project)).use { c -> buildList { while(c.moveToNext()) add(Track(c.getString(0),c.getString(1),c.getString(2),c.getInt(3)!=0)) } }
 fun timeline(project:String):List<TimelineClip> = readableDatabase.rawQuery("SELECT c.id,c.source,c.track,c.start,c.duration,c.offset,s.path FROM clip c JOIN source s ON s.id=c.source JOIN track t ON t.id=c.track WHERE t.project=? ORDER BY c.start",arrayOf(project)).use { c -> buildList { while(c.moveToNext()) add(TimelineClip(c.getString(0),c.getString(1),c.getString(2),c.getLong(3),c.getLong(4),c.getLong(5),c.getString(6))) } }
 fun split(id:String,at:Long) {
 val db=writableDatabase
 db.beginTransaction()
 try {
 val c=db.rawQuery("SELECT c.source,c.track,c.start,c.duration,c.offset FROM clip c JOIN track t ON t.id=c.track WHERE c.id=? AND t.locked=0",arrayOf(id)).use { r -> require(r.moveToFirst()); listOf(r.getString(0),r.getString(1),r.getLong(2),r.getLong(3),r.getLong(4)) }
 val start=c[2] as Long; val duration=c[3] as Long; val offset=c[4] as Long
 require(at>start && at<start+duration)
 db.execSQL("UPDATE clip SET duration=? WHERE id=?",arrayOf(at-start,id))
 db.execSQL("INSERT INTO clip(id,source,track,start,duration,offset) VALUES(?,?,?,?,?,?)",arrayOf(UUID.randomUUID().toString(),c[0],c[1],at,start+duration-at,offset+at-start))
 db.setTransactionSuccessful()
 } finally { db.endTransaction() }
 }
 fun deleteClip(id:String) { writableDatabase.execSQL("DELETE FROM clip WHERE id=? AND track IN (SELECT id FROM track WHERE locked=0)",arrayOf(id)) }
 fun lockTrack(id:String,locked:Boolean) { writableDatabase.execSQL("UPDATE track SET locked=? WHERE id=?",arrayOf(if(locked)1 else 0,id)) }

 fun editClip(id:String,target:String,start:Long,offset:Long,duration:Long,duplicate:Boolean=false):String {
  require(start>=0 && offset>=0 && duration>0 && start<=Long.MAX_VALUE-duration)
  val db=writableDatabase
  db.beginTransaction()
  try {
   val source=db.rawQuery("SELECT c.source,t.project,t.kind,s.duration FROM clip c JOIN track t ON t.id=c.track JOIN source s ON s.id=c.source WHERE c.id=? AND t.locked=0",arrayOf(id)).use { r ->
    require(r.moveToFirst()) {"Клип или дорожка заблокированы"}
    listOf(r.getString(0),r.getString(1),r.getString(2),r.getLong(3))
   }
   require(offset<=(source[3] as Long) && duration<=(source[3] as Long)-offset) {"За пределами исходника"}
   require(db.rawQuery("SELECT id FROM track WHERE id=? AND project=? AND kind=? AND locked=0",arrayOf(target,source[1] as String,source[2] as String)).use{it.moveToFirst()}) {"Несовместимая или заблокированная дорожка"}
   require(!db.rawQuery("SELECT id FROM clip WHERE track=? AND id<>? AND start<? AND start+duration>?",arrayOf(target,if(duplicate) "" else id,(start+duration).toString(),start.toString())).use{it.moveToFirst()}) {"Интервал занят"}
   val result=if(duplicate) UUID.randomUUID().toString() else id
   if(duplicate) db.execSQL("INSERT INTO clip(id,source,track,start,duration,offset) VALUES(?,?,?,?,?,?)",arrayOf(result,source[0],target,start,duration,offset))
   else db.execSQL("UPDATE clip SET track=?,start=?,duration=?,offset=? WHERE id=?",arrayOf(target,start,duration,offset,id))
   db.setTransactionSuccessful()
   return result
  } finally {db.endTransaction()}
 }
 fun addTrack(project:String,name:String,kind:String) {
  require(name.isNotBlank() && kind in listOf("video","graphic","audio"))
  writableDatabase.execSQL("INSERT INTO track(id,project,name,kind) VALUES(?,?,?,?)",arrayOf(UUID.randomUUID().toString(),project,name.trim(),kind))
 }
 fun renameTrack(id:String,name:String) {
  require(name.isNotBlank())
  writableDatabase.execSQL("UPDATE track SET name=? WHERE id=?",arrayOf(name.trim(),id))
 }

 fun importMedia(project:String,uri:android.net.Uri,track:String?,kind:String):Take {
  require(kind=="video"||kind=="audio")
  val file=newTake(project).let{if(kind=="audio")File(it.parentFile,it.nameWithoutExtension+".audio") else it}
  try {
   context.contentResolver.openInputStream(uri).use { input -> requireNotNull(input); file.outputStream().use { output -> input.copyTo(output) } }
   return register(project,file,track,kind)
  } catch(e:Exception){file.delete();throw e}
 }
}
