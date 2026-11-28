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
class ProjectStore(private val context:Context):SQLiteOpenHelper(context,"studio.db",null,1) {
 override fun onCreate(db:SQLiteDatabase) {
  db.execSQL("CREATE TABLE project(id TEXT PRIMARY KEY,name TEXT NOT NULL,mode TEXT NOT NULL)")
  db.execSQL("CREATE TABLE track(id TEXT PRIMARY KEY,project TEXT NOT NULL,name TEXT NOT NULL,kind TEXT NOT NULL,locked INTEGER NOT NULL DEFAULT 0)")
  db.execSQL("CREATE TABLE source(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,duration INTEGER NOT NULL)")
  db.execSQL("CREATE TABLE clip(id TEXT PRIMARY KEY,source TEXT NOT NULL,track TEXT NOT NULL,start INTEGER NOT NULL,duration INTEGER NOT NULL)")
 }
 override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) { error("Migration required") }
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
 fun register(project:String,file:File,track:String?):Take {
  val extractor=MediaExtractor()
  val duration=try {
   extractor.setDataSource(file.absolutePath)
   (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }.filter { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/")==true }.maxOfOrNull { if(it.containsKey(MediaFormat.KEY_DURATION)) it.getLong(MediaFormat.KEY_DURATION) else 0L } ?: 0L
  } finally { extractor.release() }
  require(duration>0) { "Нет читаемого видеопотока" }
  val id=file.nameWithoutExtension
  val db=writableDatabase
  db.beginTransaction()
  try {
   val values=ContentValues().apply { put("id",id);put("project",project);put("path",file.absolutePath);put("duration",duration) }
   val inserted=db.insertWithOnConflict("source",null,values,SQLiteDatabase.CONFLICT_IGNORE)
   if(inserted!=-1L && track!=null) {
    val valid=db.rawQuery("SELECT id FROM track WHERE id=? AND project=? AND kind='video' AND locked=0",arrayOf(track,project)).use { it.moveToFirst() }
    if(valid) {
     val end=db.rawQuery("SELECT COALESCE(MAX(start+duration),0) FROM clip WHERE track=?",arrayOf(track)).use { it.moveToFirst();it.getLong(0) }
     db.execSQL("INSERT INTO clip VALUES(?,?,?,?,?)",arrayOf(id,id,track,end,duration))
    }
   }
   db.setTransactionSuccessful()
  } finally { db.endTransaction() }
  return Take(id,file.absolutePath,duration)
 }
}
