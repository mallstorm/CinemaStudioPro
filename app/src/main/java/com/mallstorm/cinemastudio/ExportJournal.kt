package com.mallstorm.cinemastudio

import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class ExportJob(val id:String,val state:String,val file:String,val uri:String?)
internal fun ProjectStore.exportJobs(project:String?=null):List<ExportJob> =
    readableDatabase.rawQuery("SELECT id,state,path FROM export_job"+if(project==null)"" else " WHERE project=?",
        project?.let {arrayOf(it)}).use {rows->buildList {
        while(rows.moveToNext()) {
            val data=runCatching {JSONObject(rows.getString(2))}.getOrNull()
            add(ExportJob(rows.getString(0),rows.getString(1),data?.optString("file") ?: rows.getString(2),data?.optString("uri")?.takeIf {it.isNotBlank()}))
        }
    }}
internal fun ProjectStore.beginExportJob(project:String,file:File):String = UUID.randomUUID().toString().also {
    writableDatabase.execSQL("INSERT INTO export_job VALUES(?,?,?,?,?)",arrayOf(it,project,"exporting",JSONObject().put("file",file.absolutePath).toString(),System.currentTimeMillis()))
}
internal fun ProjectStore.exportState(id:String?,state:String,uri:Uri?=null) {
    if(id==null)return
    writableDatabase.writeTransaction {
        val raw=rawQuery("SELECT path FROM export_job WHERE id=?",arrayOf(id)).use {if(it.moveToFirst())it.getString(0)else return@writeTransaction}
        val data=JSONObject(raw)
        if(uri!=null)data.put("uri",uri.toString())
        execSQL("UPDATE export_job SET state=?,path=? WHERE id=?",arrayOf(state,data.toString(),id))
    }
}
internal fun ProjectStore.recoverExportJobs():Int {
    val unfinished=exportJobs().filter {it.state in setOf("exporting","publishing")}
    unfinished.forEach {job->
        job.uri?.let {value->
            val uri=Uri.parse(value)
            runCatching {
                context.contentResolver.query(uri,arrayOf(android.provider.MediaStore.Video.Media.IS_PENDING),null,null,null)?.use {
                    if(it.moveToFirst() && it.getInt(0)==1)context.contentResolver.delete(uri,null,null)
                }
            }
        }
        val file=File(job.file)
        if(file.canonicalPath.startsWith(context.cacheDir.canonicalPath+File.separator) && takesForPath(job.file)==0)file.delete()
        exportState(job.id,"interrupted")
    }
    return unfinished.size
}
private fun ProjectStore.takesForPath(path:String):Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM source WHERE path=?",arrayOf(path)).use {it.moveToFirst();it.getInt(0)}
