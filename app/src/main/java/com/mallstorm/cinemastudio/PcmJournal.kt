package com.mallstorm.cinemastudio

import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

internal fun createPcmJournal(db:SupportSQLiteDatabase) {
    db.execSQL("CREATE TABLE pending_pcm(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,cursorUs INTEGER NOT NULL)")
}
internal data class PendingPcm(val id:String,val project:String,val file:File,val cursor:Long)
internal object PcmSessions {val active=ConcurrentHashMap.newKeySet<String>()}
internal fun ProjectStore.reservePcm(project:String,file:File,cursor:Long):PendingPcm {
    require(cursor>=0)
    val value=PendingPcm(file.nameWithoutExtension,project,file,cursor)
    writableDatabase.execSQL("INSERT INTO pending_pcm VALUES(?,?,?,?)",arrayOf(value.id,project,file.absolutePath,cursor))
    return value
}
internal fun sealPcmWave(file:File) {
    require(file.length()>9644 && file.length()<=Int.MAX_VALUE){uiText(R.string.ui_98e9a63e0177)}
    val count=((file.length()-44)/2*2).toInt()
    val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray()).putInt(count+36).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(48000).putInt(96000).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(count)
    RandomAccessFile(file,"rw").use {it.setLength(count+44L);it.write(header.array());it.fd.sync()}
}
internal fun ProjectStore.finishPcm(pending:PendingPcm):String {
    val registered=takes(pending.project).firstOrNull {it.id==pending.id}
    if(registered==null)sealPcmWave(pending.file)
    return writableDatabase.writeTransaction {
        val take=registered ?: register(pending.project,pending.file,null,"audio")
        val placed=rawQuery("SELECT 1 FROM clip WHERE source=?",arrayOf(take.id)).use {it.moveToFirst()}
        if(!placed) projectCommand(pending.project,null) {
            var track=tracks(pending.project).firstOrNull {it.kind=="audio"&&!it.locked&&intervalIsFree(it.id,pending.cursor,take.durationUs)}
            if(track==null){addTrack(pending.project,uiText(R.string.ui_2a5a360bba66),"audio");track=tracks(pending.project).last {it.kind=="audio"&&!it.locked}}
            execSQL("INSERT INTO clip(id,source,track,start,duration) VALUES(?,?,?,?,?)",arrayOf(take.id,take.id,track.id,pending.cursor,take.durationUs))
            take.id
        }
        execSQL("DELETE FROM pending_pcm WHERE id=?",arrayOf(pending.id))
        take.id
    }
}
internal fun ProjectStore.recoverPcm():Int {
    val pending=readableDatabase.rawQuery("SELECT id,project,path,cursorUs FROM pending_pcm",null).use {rows->buildList {
        while(rows.moveToNext())add(PendingPcm(rows.getString(0),rows.getString(1),File(rows.getString(2)),rows.getLong(3)))
    }}
    var restored=0
    pending.filter {it.id !in PcmSessions.active}.forEach {entry->
        val expected=File(context.filesDir,"projects/${entry.project}").canonicalPath+File.separator
        if(entry.file.canonicalPath.startsWith(expected)) {
            try {finishPcm(entry);restored++}
            catch(error:IllegalArgumentException) {
                val referenced=readableDatabase.rawQuery("SELECT 1 FROM source WHERE path=?",arrayOf(entry.file.absolutePath)).use {it.moveToFirst()}
                if(!referenced)entry.file.delete()
                writableDatabase.execSQL("DELETE FROM pending_pcm WHERE id=?",arrayOf(entry.id))
            }
        }
    }
    return restored
}
