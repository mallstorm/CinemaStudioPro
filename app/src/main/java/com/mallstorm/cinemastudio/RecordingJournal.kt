package com.mallstorm.cinemastudio

import androidx.sqlite.db.SupportSQLiteDatabase
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class TakeDestination(val trackId: String?, val cursorUs: Long? = null,val audioTrackId:String?=null) {
    init { require(cursorUs == null || cursorUs >= 0) }
}

internal data class PendingTake(val projectId: String, val file: File, val destination: TakeDestination,val info:String="{}") {
    val id: String get() = file.nameWithoutExtension
}

internal enum class TakePlacement { TIMELINE, LIBRARY, TARGET_UNAVAILABLE, UNREADABLE }
internal data class FinishedTake(val placement: TakePlacement, val take: Take? = null)

internal data class RecordingRecovery(val saved: Int, val unreadable: Int) {
    fun description(): String = listOfNotNull(
        uiText(R.string.ui_7828c577b288 ,saved).takeIf { saved > 0 },
        uiText(R.string.ui_135074edb285 ,unreadable).takeIf { unreadable > 0 },
    ).joinToString(" · ")
}

internal const val START_RECORDING_SPACE = 100L * 1024 * 1024
internal const val STOP_RECORDING_SPACE = 64L * 1024 * 1024

// Excludes open CameraX sessions when an Activity is recreated in the same process.
private val activeTakes = ConcurrentHashMap.newKeySet<String>()

internal fun ProjectStore.reserveTake(project: String, destination: TakeDestination,metadata:String="{}"): PendingTake {
    val info=org.json.JSONObject(metadata).put("audioTrack",destination.audioTrackId)
    val pending = PendingTake(project,newTake(project),destination,info.toString())
    check((pending.file.parentFile?.usableSpace ?: 0L) >= START_RECORDING_SPACE) { uiText(R.string.ui_dd5e081aa674) }
    activeTakes.add(pending.id)
    try {
        writableDatabase.execSQL(
            "INSERT INTO pending_take(id,project,path,videoTrack,atUs,info) VALUES(?,?,?,?,?,?)",
            arrayOf(pending.id,project,pending.file.absolutePath,destination.trackId,destination.cursorUs,pending.info),
        )
        return pending
    } catch (error: Exception) {
        activeTakes.remove(pending.id)
        throw error
    }
}

internal fun ProjectStore.finishTake(pending: PendingTake): FinishedTake {
    try {
        val existing = findTake(pending.projectId, pending.id)
        if (existing != null) return FinishedTake(TakePlacement.LIBRARY, existing)
        val streams = readTakeStreams(pending.file)
        val db = writableDatabase
        val result = db.writeTransaction {
            val previous = findTake(pending.projectId, pending.id)
            if (previous != null) return@writeTransaction FinishedTake(TakePlacement.LIBRARY, previous)

            val reservation = rawQuery("SELECT 1 FROM pending_take WHERE id=? AND project=? AND path=?",
                arrayOf(pending.id, pending.projectId, pending.file.absolutePath)).use { it.moveToFirst() }
            check(reservation) { uiText(R.string.ui_9698ecbefa30) }

            val take = streams?.let { Take(pending.id, pending.file.absolutePath, it.videoUs) }
            if (take != null) execSQL(
                "INSERT INTO source(id,project,path,duration,audioDuration) VALUES(?,?,?,?,?)",
                arrayOf(take.id, pending.projectId, take.path, take.durationUs, requireNotNull(streams).audioUs),
            )
            val placement = if (take == null) TakePlacement.UNREADABLE
                else insertRecordedClip(pending.projectId, pending.destination, requireNotNull(streams).audioUs, take)
            if(take!=null) {
                val info=org.json.JSONObject(pending.info).put("fileStreams",org.json.JSONObject(requireNotNull(streams).metadata)).put("durationUs",take.durationUs)
                    .put("audioDurationUs",requireNotNull(streams).audioUs)
                saveTakeInfo(take.id,TakeInfo(info.optString("scene"),info.optInt("take",1).coerceAtLeast(1),false,info.toString()))
                val profile=info.optDouble("profileTemperature",0.0).toFloat().coerceIn(-1f,1f)
                check(StudioSettings.prefs(context,pending.projectId).edit().putFloat("temperature_${take.id}",profile).commit())
            }
            execSQL("DELETE FROM pending_take WHERE id=?", arrayOf(pending.id))
            FinishedTake(placement, take)
        }
        if (result.placement == TakePlacement.UNREADABLE) pending.file.delete()
        return result
    } finally {
        activeTakes.remove(pending.id)
    }
}

internal fun ProjectStore.recoverTakes(): RecordingRecovery {
    val pending = readableDatabase.rawQuery("SELECT project,path,videoTrack,atUs,info FROM pending_take ORDER BY rowid", null)
        .use { rows ->
            buildList {
                while (rows.moveToNext()) add(PendingTake(
                    rows.getString(0), File(rows.getString(1)),
                    TakeDestination(rows.getString(2),if(rows.isNull(3))null else rows.getLong(3),
                        org.json.JSONObject(rows.getString(4)).optString("audioTrack").takeIf {it.isNotBlank()}),
                    rows.getString(4),
                ))
            }
        }
    var saved = 0
    var unreadable = 0
    pending.forEach { entry ->
        if (activeTakes.add(entry.id)) {
            if (finishTake(entry).take == null) unreadable++ else saved++
        }
    }
    return RecordingRecovery(saved, unreadable)
}

private fun ProjectStore.findTake(project: String, id: String): Take? =
    readableDatabase.rawQuery("SELECT path,duration FROM source WHERE project=? AND id=?", arrayOf(project, id))
        .use { if (it.moveToFirst()) Take(id, it.getString(0), it.getLong(1)) else null }

internal fun ProjectStore.placeSavedTake(project: String, takeId: String, destination: TakeDestination): TakePlacement =
    writableDatabase.writeTransaction {
        val take = findTake(project, takeId) ?: error(uiText(R.string.ui_ca081bcbe347))
        if (rawQuery("SELECT 1 FROM clip WHERE source=? LIMIT 1", arrayOf(take.id)).use { it.moveToFirst() }) {
            return@writeTransaction TakePlacement.TIMELINE
        }
        val audioDuration = rawQuery("SELECT audioDuration FROM source WHERE id=?", arrayOf(takeId))
            .use { it.moveToFirst(); it.getLong(0) }
        insertRecordedClip(project, destination, audioDuration, take)
    }

private fun SupportSQLiteDatabase.insertRecordedClip(
    project: String, destination: TakeDestination, audioDurationUs: Long, take: Take,
): TakePlacement {
    val target = destination.trackId ?: return TakePlacement.LIBRARY
    if (!isUnlockedTrack(target, project, "video")) return TakePlacement.TARGET_UNAVAILABLE
    val start = destination.cursorUs ?: rawQuery(
        "SELECT COALESCE(MAX(start+duration),0) FROM clip WHERE track=?", arrayOf(target),
    ).use { it.moveToFirst(); it.getLong(0) }
    val duration = if (audioDurationUs > 0) minOf(take.durationUs, audioDurationUs) else take.durationUs
    if (start > Long.MAX_VALUE - duration || !intervalIsFree(target, start, duration)) {
        return TakePlacement.TARGET_UNAVAILABLE
    }

    val sound = if(audioDurationUs>0) destination.audioTrackId?.takeIf {
        isUnlockedTrack(it,project,"audio") && intervalIsFree(it,start,duration)
    } ?: cameraAudioTrack(project,start,duration) else null
    val link = sound?.let { UUID.randomUUID().toString() }
    execSQL(
        "INSERT INTO clip(id,source,track,start,duration,linkGroup,embeddedAudio) VALUES(?,?,?,?,?,?,?)",
        arrayOf(take.id, take.id, target, start, duration, link, if (sound == null) 1 else 0),
    )
    if (sound != null) execSQL(
        "INSERT INTO clip(id,source,track,start,duration,linkGroup) VALUES(?,?,?,?,?,?)",
        arrayOf(UUID.randomUUID().toString(), take.id, sound, start, duration, link),
    )
    return TakePlacement.TIMELINE
}

private fun SupportSQLiteDatabase.cameraAudioTrack(project: String, start: Long, duration: Long): String {
    val tracks = rawQuery(
        "SELECT id FROM track WHERE project=? AND kind='audio' AND locked=0 ORDER BY (name='Звук камеры') DESC,rowid",
        arrayOf(project),
    ).use { rows -> buildList { while (rows.moveToNext()) add(rows.getString(0)) } }
    tracks.firstOrNull { intervalIsFree(it, start, duration) }?.let { return it }
    return UUID.randomUUID().toString().also {
        execSQL("INSERT INTO track(id,project,name,kind) VALUES(?,?,?,'audio')", arrayOf(it, project, "Звук камеры"))
    }
}

internal fun SupportSQLiteDatabase.isUnlockedTrack(id: String, project: String, kind: String): Boolean =
    rawQuery("SELECT 1 FROM track WHERE id=? AND project=? AND kind=? AND locked=0", arrayOf(id, project, kind))
        .use { it.moveToFirst() }

internal fun SupportSQLiteDatabase.intervalIsFree(track: String, start: Long, duration: Long, except: String = ""): Boolean =
    rawQuery(
        "SELECT 1 FROM clip WHERE track=? AND id<>? AND start<CAST(? AS INTEGER) AND start+duration>CAST(? AS INTEGER) LIMIT 1",
        arrayOf(track, except, (start + duration).toString(), start.toString()),
    ).use { !it.moveToFirst() }

internal fun <T> SupportSQLiteDatabase.writeTransaction(action: SupportSQLiteDatabase.() -> T): T {
    val previous=StudioTransactions.database.get()
    val outer=StudioTransactions.notifications.get()==null
    if(outer) StudioTransactions.notifications.set(mutableListOf())
    StudioTransactions.database.set(this)
    var begun=false
    var success=false
    var committed=false
    try {
        beginTransaction();begun=true
        val result=action()
        setTransactionSuccessful();success=true
        return result
    } finally {
        try {if(begun) endTransaction();committed=success}
        finally {
            StudioTransactions.database.set(previous)
            if(outer) {
                val notifications=StudioTransactions.notifications.get().orEmpty()
                StudioTransactions.notifications.remove()
                if(committed) notifications.forEach {it()}
            }
        }
    }
}

private data class TakeStreams(val videoUs: Long, val audioUs: Long,val metadata:String)

private fun readTakeStreams(file: File): TakeStreams? {
    if (!file.isFile || file.length() == 0L) return null
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(file.absolutePath)
        var videoUs = 0L
        var audioUs = 0L
        val metadata=org.json.JSONObject()
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if ((!mime.startsWith("video/") && !mime.startsWith("audio/")) ||
                !format.containsKey(MediaFormat.KEY_DURATION)) continue
            if (!hasTakeSample(file, index)) continue
            val duration = format.getLong(MediaFormat.KEY_DURATION)
            val stream=org.json.JSONObject().put("mime",mime).put("durationUs",duration)
            listOf(MediaFormat.KEY_ROTATION,MediaFormat.KEY_WIDTH,MediaFormat.KEY_HEIGHT,MediaFormat.KEY_FRAME_RATE,MediaFormat.KEY_SAMPLE_RATE,
                MediaFormat.KEY_CHANNEL_COUNT,MediaFormat.KEY_BIT_RATE).forEach {key->
                if(format.containsKey(key))runCatching {stream.put(key,format.getInteger(key))}
            }
            if(mime.startsWith("video/")) {
                val times=MediaExtractor()
                try {
                    times.setDataSource(file.absolutePath);times.selectTrack(index)
                    var first=-1L;var last=-1L;var count=0
                    while(count<120 && times.sampleTime>=0) {
                        val time=times.sampleTime
                        if(first<0)first=time
                        last=maxOf(last,time);count++
                        if(!times.advance())break
                    }
                    if(count>1 && last>first)stream.put("timestampFps",(count-1)*1_000_000.0/(last-first))
                } finally {times.release()}
            }
            metadata.put(if(mime.startsWith("video/"))"video" else "audio",stream)
            if (mime.startsWith("video/")) videoUs = maxOf(videoUs, duration)
            if (mime.startsWith("audio/")) audioUs = maxOf(audioUs, duration)
        }
        if (videoUs > 0) TakeStreams(videoUs, audioUs,metadata.toString()) else null
    } catch (_: java.io.IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } finally {
        extractor.release()
    }
}

private fun hasTakeSample(file: File, track: Int): Boolean {
    val samples = MediaExtractor()
    return try {
        samples.setDataSource(file.absolutePath)
        samples.selectTrack(track)
        samples.sampleTrackIndex == track
    } finally {
        samples.release()
    }
}
