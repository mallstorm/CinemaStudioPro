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
class ProjectStore(internal val context:Context):SQLiteOpenHelper(context,"studio.db",null,7) {
 private val editHistory by lazy { TimelineEditHistory(this, context) }

 internal fun historyState(project: String) = editHistory.state(project)
 internal fun undoEdit(project: String) = editHistory.undo(project)
 internal fun redoEdit(project: String) = editHistory.redo(project)
 override fun onCreate(db:SQLiteDatabase) {
  db.execSQL("CREATE TABLE project(id TEXT PRIMARY KEY,name TEXT NOT NULL,mode TEXT NOT NULL)")
  db.execSQL("CREATE TABLE track(id TEXT PRIMARY KEY,project TEXT NOT NULL,name TEXT NOT NULL,kind TEXT NOT NULL,locked INTEGER NOT NULL DEFAULT 0,placement TEXT NOT NULL DEFAULT 'full')")
  db.execSQL("CREATE TABLE source(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,duration INTEGER NOT NULL,audioDuration INTEGER NOT NULL DEFAULT 0)")
  db.execSQL("CREATE TABLE clip(id TEXT PRIMARY KEY,source TEXT NOT NULL,track TEXT NOT NULL,start INTEGER NOT NULL,duration INTEGER NOT NULL,offset INTEGER NOT NULL DEFAULT 0,fadeIn INTEGER NOT NULL DEFAULT 0,fadeOut INTEGER NOT NULL DEFAULT 0,linkGroup TEXT,embeddedAudio INTEGER NOT NULL DEFAULT 1)")
  createPendingTable(db)
  createStudioFeatures(db)
  createMarkers(db)
  createPcmJournal(db)
 }
 override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) {
  if(oldVersion<2) db.execSQL("ALTER TABLE clip ADD COLUMN offset INTEGER NOT NULL DEFAULT 0")
  if(oldVersion<3) {
   db.execSQL("ALTER TABLE track ADD COLUMN placement TEXT NOT NULL DEFAULT 'full'")
   db.execSQL("ALTER TABLE clip ADD COLUMN fadeIn INTEGER NOT NULL DEFAULT 0")
   db.execSQL("ALTER TABLE clip ADD COLUMN fadeOut INTEGER NOT NULL DEFAULT 0")
  }
  if(oldVersion<4) {
   db.execSQL("ALTER TABLE source ADD COLUMN audioDuration INTEGER NOT NULL DEFAULT 0")
   db.execSQL("ALTER TABLE clip ADD COLUMN linkGroup TEXT")
   db.execSQL("ALTER TABLE clip ADD COLUMN embeddedAudio INTEGER NOT NULL DEFAULT 1")
   createPendingTable(db)
  }
  if(oldVersion<5) createStudioFeatures(db)
  if(oldVersion<6) createMarkers(db)
  if(oldVersion<7) createPcmJournal(db)
 }

 private fun createPendingTable(db:SQLiteDatabase) {
  db.execSQL("CREATE TABLE pending_take(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,videoTrack TEXT,atUs INTEGER)")
 }

 fun create(name:String,mode:String):Project {
  require(name.isNotBlank())
  require(mode in listOf("Фильм","Шоу"))
  val p=Project(UUID.randomUUID().toString(),name.trim(),mode)
  val db=writableDatabase
  db.beginTransaction()
  try {
   db.execSQL("INSERT INTO project VALUES(?,?,?)",arrayOf(p.id,p.name,p.mode))
   val names=if(mode=="Фильм") listOf(uiText(R.string.ui_748537191265),uiText(R.string.ui_05e79196a933),uiText(R.string.ui_e9ad7f02064e),"Звук камеры",uiText(R.string.ui_ef25822600f9),uiText(R.string.ui_26d99df6eab5),uiText(R.string.ui_3caa394b1ec3)) else listOf(uiText(R.string.ui_ae92d8657eb8),uiText(R.string.ui_c07183836835),uiText(R.string.ui_f573c252a73d),"Звук камеры",uiText(R.string.ui_24a0d703afd4),uiText(R.string.ui_26d99df6eab5),uiText(R.string.ui_4a767f2aa26a))
   names.forEachIndexed { i,n -> db.execSQL("INSERT INTO track(id,project,name,kind) VALUES(?,?,?,?)",arrayOf(UUID.randomUUID().toString(),p.id,n,if(i<2)"video" else if(i==2)"graphic" else "audio")) }
   db.setTransactionSuccessful()
  } finally { db.endTransaction() }
  return p
 }
 @Synchronized
 fun openControlProject(): Project {
  projects().firstOrNull { it.id == CONTROL_PROJECT_ID }?.let { return it }
  val fixture=ControlProject.load(context.assets)
  val project=Project(CONTROL_PROJECT_ID,fixture.name,"Шоу")
  val directory=File(context.filesDir,"projects/${project.id}/"+UUID.randomUUID()).apply {
   check(mkdirs()) { uiText(R.string.ui_5e5cf38ea295) }
  }
  var saved=false
  try {
   val uniqueAssets=fixture.tracks.flatMap { it.clips }.groupBy { it.file }
   val sources=uniqueAssets.mapValues { (name, clips) ->
    require(File(name).name==name)
    val file=File(directory,name)
    context.assets.open("$CONTROL_ASSET_DIR/$name").use { input ->
     file.outputStream().use { output -> check(input.copyTo(output)>0) }
    }
    Take(UUID.randomUUID().toString(),file.absolutePath,clips.maxOf { it.durationUs })
   }
   val db=writableDatabase
   db.beginTransaction()
   try {
    projects().firstOrNull { it.id == CONTROL_PROJECT_ID }?.let { return it }
    db.execSQL("INSERT INTO project VALUES(?,?,?)",arrayOf(project.id,project.name,project.mode))
    sources.values.forEach {
     db.execSQL("INSERT INTO source(id,project,path,duration) VALUES(?,?,?,?)",arrayOf(it.id,project.id,it.path,it.durationUs))
    }
    fixture.tracks.forEach { track ->
     val trackId=UUID.randomUUID().toString()
     db.execSQL("INSERT INTO track(id,project,name,kind,placement) VALUES(?,?,?,?,?)",
      arrayOf(trackId,project.id,track.name,track.kind,track.placement.key))
     track.clips.forEach { clip ->
      val source=sources.getValue(clip.file)
      db.execSQL("INSERT INTO clip(id,source,track,start,duration,fadeIn,fadeOut) VALUES(?,?,?,?,?,?,?)",
       arrayOf(UUID.randomUUID().toString(),source.id,trackId,clip.startUs,clip.durationUs,clip.fadeInUs,clip.fadeOutUs))
     }
    }
    db.setTransactionSuccessful()
   } finally { db.endTransaction() }
   saved=true
   return project
  } finally {
   if(!saved) directory.deleteRecursively()
  }
 }

 /** Removes the project with its recordings and settings. Videos already exported to the gallery stay. */
 @Synchronized
 fun deleteProject(id:String) {
  require(id.isNotBlank() && '/' !in id && id != "." && id != "..")
  writableDatabase.writeTransaction {
   val key=arrayOf(id)
   execSQL("DELETE FROM clip WHERE track IN (SELECT id FROM track WHERE project=?)",key)
   execSQL("DELETE FROM take_info WHERE source IN (SELECT id FROM source WHERE project=?)",key)
   listOf("track","source","scene","marker","pending_take","pending_pcm","export_job","studio_setting").forEach {
    execSQL("DELETE FROM $it WHERE project=?",key)
   }
   execSQL("DELETE FROM project WHERE id=?",key)
  }
  editHistory.forget(id)
  StudioSettings.forget(id)
  listOf("studio_fx_$id","lighting_$id").forEach {context.deleteSharedPreferences(it)}
  File(context.filesDir,"projects/$id").deleteRecursively()
 }

 fun projects():List<Project> = readableDatabase.rawQuery("SELECT id,name,mode FROM project ORDER BY rowid DESC",null).use { c -> buildList { while(c.moveToNext()) add(Project(c.getString(0),c.getString(1),c.getString(2))) } }
 fun takes(project:String):List<Take> = readableDatabase.rawQuery("SELECT id,path,duration FROM source WHERE project=? ORDER BY rowid DESC",arrayOf(project)).use { c -> buildList { while(c.moveToNext()) add(Take(c.getString(0),c.getString(1),c.getLong(2))) } }
 fun videoTracks(project:String):List<Pair<String,String>> = readableDatabase.rawQuery("SELECT id,name FROM track WHERE project=? AND kind='video' AND locked=0 ORDER BY sortIndex,rowid",arrayOf(project)).use { c -> buildList { while(c.moveToNext()) add(c.getString(0) to c.getString(1)) } }
 fun newTake(project:String):File = File(context.filesDir,"projects/$project").apply { mkdirs() }.resolve(UUID.randomUUID().toString()+".mp4")
 fun register(project:String,file:File,track:String?,kind:String="video"):Take {
  val duration=if(kind=="graphic"){
   val bounds=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
   android.graphics.BitmapFactory.decodeFile(file.absolutePath,bounds)
   require(bounds.outWidth>0 && bounds.outHeight>0) { uiText(R.string.ui_4b8635219656) }
   5_000_000L
  }else{
  val extractor=MediaExtractor()
  try {
   extractor.setDataSource(file.absolutePath)
   val formats=(0 until extractor.trackCount).map {it to extractor.getTrackFormat(it)}
    .filter {it.second.getString(MediaFormat.KEY_MIME)?.startsWith(kind+"/")==true}
   require(formats.isNotEmpty()) {uiText(R.string.ui_d07eb579beda)}
   val codecs=android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
   formats.forEach {(index,format)->
    require(format.getString(MediaFormat.KEY_MIME)=="audio/raw" || codecs.findDecoderForFormat(format)!=null) {uiText(R.string.ui_27971803e0d0 ,format.getString(MediaFormat.KEY_MIME))}
    extractor.selectTrack(index)
    require(extractor.readSampleData(java.nio.ByteBuffer.allocate(if(format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(8*1024*1024,64*1024*1024) else 8*1024*1024),0)>0) {uiText(R.string.ui_c5d2180601c9)}
    extractor.unselectTrack(index)
   }
   formats.maxOfOrNull {(_,format)->if(format.containsKey(MediaFormat.KEY_DURATION))format.getLong(MediaFormat.KEY_DURATION) else 0L} ?: 0L
  } finally { extractor.release() }
  }
  require(duration>0) { uiText(R.string.ui_98f6eae6b1bc) }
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

 data class TimelineClip(
  val id:String,val source:String,val track:String,val start:Long,val duration:Long,val offset:Long,val path:String,
  val fadeInUs:Long=0,val fadeOutUs:Long=0,val linkGroup:String?=null,val embeddedAudio:Boolean=true
 )
 data class Track(val id:String,val name:String,val kind:String,val locked:Boolean,val placement:FramePlacement,val hidden:Boolean=false,val order:Int=0)
 fun tracks(project:String):List<Track> = readableDatabase.rawQuery("SELECT id,name,kind,locked,placement,hidden,sortIndex FROM track WHERE project=? ORDER BY sortIndex,rowid",arrayOf(project)).use { c -> buildList { while(c.moveToNext()) add(Track(c.getString(0),c.getString(1),c.getString(2),c.getInt(3)!=0,FramePlacement.from(c.getString(4)),c.getInt(5)!=0,c.getInt(6))) } }
 fun timeline(project:String):List<TimelineClip> = readableDatabase.rawQuery("SELECT c.id,c.source,c.track,c.start,c.duration,c.offset,s.path,c.fadeIn,c.fadeOut,c.linkGroup,c.embeddedAudio FROM clip c JOIN source s ON s.id=c.source JOIN track t ON t.id=c.track WHERE t.project=? ORDER BY c.start",arrayOf(project)).use { c -> buildList { while(c.moveToNext()) add(TimelineClip(c.getString(0),c.getString(1),c.getString(2),c.getLong(3),c.getLong(4),c.getLong(5),c.getString(6),c.getLong(7),c.getLong(8),c.getString(9),c.getInt(10)!=0)) } }
 fun split(id:String,at:Long) = editHistory.command(id) {
    val clips = editableGroup(id)
    val nextLink = clips.first().link?.let { UUID.randomUUID().toString() }
    clips.forEach { clip ->
        require(at > clip.start && at < clip.start + clip.duration) { uiText(R.string.ui_2ba31925c000) }
        val left = at - clip.start
        val right = clip.duration - left
        execSQL("UPDATE clip SET duration=?,fadeIn=?,fadeOut=0 WHERE id=?",
            arrayOf(left, clip.fadeIn.coerceAtMost(left), clip.id))
        val rightId = UUID.randomUUID().toString()
        insertClip(clip.copy(id = rightId, start = at, duration = right,
            offset = clip.offset + left, fadeIn = 0, fadeOut = clip.fadeOut.coerceAtMost(right), link = nextLink))
        copyClipColor(clip.project, clip.id, rightId)
    }
    id
 }

 fun deleteClip(id:String) = editHistory.command(id) {
    editableGroup(id).forEach { execSQL("DELETE FROM clip WHERE id=?", arrayOf(it.id)) }
    null
 }

 fun unlinkClip(id:String) = editHistory.command(id) {
    editableGroup(id).forEach { execSQL("UPDATE clip SET linkGroup=NULL WHERE id=?", arrayOf(it.id)) }
    id
 }

 fun joinClips(id: String): String = requireNotNull(editHistory.command(id) {
    val left = editableGroup(id)
    val selected = left.first()
    val rightId = rawQuery(
        "SELECT id FROM clip WHERE track=? AND start=CAST(? AS INTEGER) ORDER BY id LIMIT 1",
        arrayOf(selected.track, (selected.start + selected.duration).toString()),
    ).use {
        require(it.moveToFirst()) { uiText(R.string.ui_1c27e1e77721) }
        it.getString(0)
    }
    val right = editableGroup(rightId)
    require(left.size == right.size && left.map { it.track }.toSet() == right.map { it.track }.toSet()) {
        uiText(R.string.ui_5f98a6ca797e)
    }
    val settings = StudioSettings.prefs(context, selected.project)
    val pairs = left.map { before -> before to right.single { it.track == before.track } }
    pairs.forEach { (before, after) ->
        require(before.project == after.project && before.source == after.source &&
            before.start + before.duration == after.start &&
            before.offset + before.duration == after.offset &&
            before.embeddedAudio == after.embeddedAudio) {
            uiText(R.string.ui_08799a7e9b4f)
        }
        require(before.fadeOut == 0L && after.fadeIn == 0L) {
            uiText(R.string.ui_a290c4a2607f)
        }
        require(clipColorValues(settings, before.id) == clipColorValues(settings, after.id) && settings.getString("lut_${before.id}",null)==settings.getString("lut_${after.id}",null)) {
            uiText(R.string.ui_19840ef8f6f4)
        }
        require(after.duration <= before.sourceDuration - before.offset - before.duration) {
            uiText(R.string.ui_fe6c792a15c7)
        }
    }
    pairs.forEach { (before, after) ->
        execSQL("UPDATE clip SET duration=?,fadeOut=? WHERE id=?",
            arrayOf(before.duration + after.duration, after.fadeOut, before.id))
        execSQL("DELETE FROM clip WHERE id=?", arrayOf(after.id))
    }
    id
 })

 fun lockTrack(id:String,locked:Boolean) {
    writableDatabase.execSQL("UPDATE track SET locked=? WHERE id=?",arrayOf(if(locked)1 else 0,id))
 }

 fun editClip(
    id:String,target:String,start:Long,offset:Long,duration:Long,
    duplicate:Boolean=false,fadeInUs:Long=0,fadeOutUs:Long=0
 ):String = requireNotNull(editHistory.command(id) {
    require(start >= 0 && offset >= 0 && duration > 0 && start <= Long.MAX_VALUE - duration)
    require(fadeInUs in 0..duration && fadeOutUs in 0..duration) {uiText(R.string.ui_0e7755b7764a)}
    val group = editableGroup(id)
    val newLink = if (duplicate && group.first().link != null) UUID.randomUUID().toString() else group.first().link
    val updated = group.map { original ->
        val active = original.id == id
        val track = if (active) target else original.track
        require(isUnlockedTrack(track, original.project, original.kind)) {uiText(R.string.ui_8b2baf235ad4)}
        require(offset <= original.sourceDuration && duration <= original.sourceDuration - offset) {uiText(R.string.ui_e547b0e69357)}
        require(intervalIsFree(track, start, duration, if (duplicate) "" else original.id)) {
            if (active) uiText(R.string.ui_64366223daea) else uiText(R.string.ui_138b3966d8c7)
        }
        original.copy(id = if (duplicate) UUID.randomUUID().toString() else original.id,
            track = track, start = start, offset = offset, duration = duration, link = newLink,
            fadeIn = if (active) fadeInUs else original.fadeIn.coerceAtMost(duration),
            fadeOut = if (active) fadeOutUs else original.fadeOut.coerceAtMost(duration))
    }
    updated.forEachIndexed { index, clip ->
        if (duplicate) {
            insertClip(clip)
            copyClipColor(clip.project, group[index].id, clip.id)
        } else execSQL(
            "UPDATE clip SET track=?,start=?,offset=?,duration=?,fadeIn=?,fadeOut=? WHERE id=?",
            arrayOf(clip.track,clip.start,clip.offset,clip.duration,clip.fadeIn,clip.fadeOut,clip.id),
        )
    }
    updated.first().id
 })

 private fun copyClipColor(project:String,from:String,to:String) {
    copyClipParameters(StudioSettings.prefs(context,project),from,to)
 }
 internal fun setClipParameters(id:String,values:Map<String,Float>,lut:String?=null,updateLut:Boolean=false)=editHistory.command(id) {
    val selected=editableGroup(id).first()
    val edit=StudioSettings.prefs(context,selected.project).edit()
    values.forEach {(key,value)->
        require(key in CLIP_PARAMETER_DEFAULTS && value.isFinite())
        edit.putFloat("${key}_$id",value)
    }
    if(updateLut)edit.putString("lut_$id",lut)
    check(edit.commit())
    id
 }
 internal fun projectCommand(project:String,selection:String?,operation:SQLiteDatabase.()->String?) =
    editHistory.projectCommand(project,selection,operation)

 private data class EditableClip(
    val id:String,val source:String,val track:String,val project:String,val kind:String,val locked:Boolean,
    val sourceDuration:Long,val start:Long,val duration:Long,val offset:Long,val fadeIn:Long,val fadeOut:Long,
    val link:String?,val embeddedAudio:Boolean,
 )

 private fun SQLiteDatabase.editableGroup(id:String):List<EditableClip> {
    val group = rawQuery(
        """SELECT c.id,c.source,c.track,t.project,t.kind,t.locked,
            CASE WHEN t.kind='graphic' THEN 9223372036854775807 WHEN t.kind='audio' AND s.audioDuration>0 THEN s.audioDuration ELSE s.duration END,c.start,c.duration,c.offset,
            c.fadeIn,c.fadeOut,c.linkGroup,c.embeddedAudio
            FROM clip c JOIN track t ON t.id=c.track JOIN source s ON s.id=c.source
            WHERE c.id=? OR c.linkGroup=(SELECT linkGroup FROM clip WHERE id=?)
            ORDER BY (c.id=?) DESC""",
        arrayOf(id,id,id),
    ).use { rows ->
        buildList {
            while (rows.moveToNext()) add(EditableClip(
                rows.getString(0),rows.getString(1),rows.getString(2),rows.getString(3),rows.getString(4),
                rows.getInt(5)!=0,rows.getLong(6),rows.getLong(7),rows.getLong(8),rows.getLong(9),
                rows.getLong(10),rows.getLong(11),rows.getString(12),rows.getInt(13)!=0,
            ))
        }
    }
    require(group.isNotEmpty() && group.none { it.locked }) {uiText(R.string.ui_bfe67924780f)}
    return group
 }

 private fun SQLiteDatabase.insertClip(clip:EditableClip) {
    execSQL(
        "INSERT INTO clip(id,source,track,start,duration,offset,fadeIn,fadeOut,linkGroup,embeddedAudio) VALUES(?,?,?,?,?,?,?,?,?,?)",
        arrayOf(clip.id,clip.source,clip.track,clip.start,clip.duration,clip.offset,clip.fadeIn,clip.fadeOut,clip.link,
            if (clip.embeddedAudio) 1 else 0),
    )
 }
 fun addTrack(project:String,name:String,kind:String) {
  require(name.isNotBlank() && kind in listOf("video","graphic","audio"))
  writableDatabase.execSQL("INSERT INTO track(id,project,name,kind,sortIndex) VALUES(?,?,?,?,(SELECT COALESCE(MAX(sortIndex),0)+1 FROM track WHERE project=?))",arrayOf(UUID.randomUUID().toString(),project,name.trim(),kind,project))
 }
 fun renameTrack(id:String,name:String) {
  require(name.isNotBlank())
  writableDatabase.execSQL("UPDATE track SET name=? WHERE id=?",arrayOf(name.trim(),id))
 }

 fun importMedia(project:String,uri:android.net.Uri,track:String?,kind:String):Take {
  val extension=when(kind){
   "video" -> "mp4"
   "audio" -> "audio"
   "graphic" -> "png"
   else -> error(uiText(R.string.ui_80e4e43d7fd8))
  }
  val file=newTake(project).let{File(it.parentFile,it.nameWithoutExtension+"."+extension)}
  try {
   val reserve=128L*1024*1024
   val declared=context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.SIZE),null,null,null)?.use {
    if(it.moveToFirst() && !it.isNull(0))it.getLong(0) else -1L
   } ?: -1L
   require(file.parentFile!!.usableSpace>reserve+declared.coerceAtLeast(0)) {uiText(R.string.ui_40400c68389c)}
   context.contentResolver.openInputStream(uri).use { input ->
    requireNotNull(input)
    file.outputStream().use { output ->
     val buffer=ByteArray(256*1024)
     var total=0L
     while(true) {
      val count=input.read(buffer)
      if(count<0)break
      require(file.parentFile!!.usableSpace>reserve+count) {uiText(R.string.ui_f3cc9c266a51)}
      output.write(buffer,0,count);total+=count
     }
     require(total>0) {uiText(R.string.ui_4cbab2b885a4)}
    }
   }
   return register(project,file,track,kind)
  } catch(e:Exception){file.delete();throw e}
 }
}
