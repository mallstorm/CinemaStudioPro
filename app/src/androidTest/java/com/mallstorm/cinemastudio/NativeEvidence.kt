package com.mallstorm.cinemastudio

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.io.File

/** Preserve actual renderer output before Gradle uninstalls the instrumented app. */
internal fun saveNativeEvidence(context:Context,file:File,name:String) {
    if(Build.VERSION.SDK_INT<29)return
    val resolver=context.contentResolver
    val values=ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME,name)
        put(MediaStore.Downloads.MIME_TYPE,"video/mp4")
        put(MediaStore.Downloads.RELATIVE_PATH,"Download/CinemaAcceptance")
        put(MediaStore.Downloads.IS_PENDING,1)
    }
    val uri=requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values))
    try {
        requireNotNull(resolver.openOutputStream(uri)).use {out->file.inputStream().use {it.copyTo(out)}}
        check(resolver.update(uri,ContentValues().apply {put(MediaStore.Downloads.IS_PENDING,0)},null,null)==1)
    }catch(error:Exception){resolver.delete(uri,null,null);throw error}
}
