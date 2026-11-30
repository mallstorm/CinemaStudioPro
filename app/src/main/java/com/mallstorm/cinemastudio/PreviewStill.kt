package com.mallstorm.cinemastudio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Saves the visible viewfinder frame as JPEG without adding a third camera use case. */
internal fun savePreviewStill(context: Context, bitmap: Bitmap) {
    val name = "Cinema-still-${System.currentTimeMillis()}.jpg"
    if (Build.VERSION.SDK_INT < 29) {
        val folder = requireNotNull(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES))
        File(folder, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        return
    }
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CinemaStudioPro")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
    try {
        requireNotNull(resolver.openOutputStream(uri)).use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    } catch (error: Exception) {
        resolver.delete(uri, null, null)
        throw error
    }
}
