package com.mallstorm.cinemastudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val THUMBNAIL_WIDTH = 128
internal const val THUMBNAIL_HEIGHT = 72

/** The middle of the clip, scaled to the thumbnail size with a centre crop. Null for unreadable media. */
internal fun clipStill(path: String, atUs: Long): Bitmap? = runCatching {
    val image = path.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg")
    val frame = if (image) BitmapFactory.decodeFile(path) else {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally { retriever.release() }
    }
    frame?.let { android.media.ThumbnailUtils.extractThumbnail(it, THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT) }
}.getOrNull()

/** Tiles show the user's own frame; empty until it is decoded. */
@Composable
internal fun rememberLookThumbnails(path: String, atUs: Long): Map<StudioLook, ImageBitmap> {
    var result by remember(path, atUs) { mutableStateOf<Map<StudioLook, ImageBitmap>>(emptyMap()) }
    LaunchedEffect(path, atUs) {
        result = withContext(Dispatchers.Default) {
            val still = clipStill(path, atUs) ?: return@withContext emptyMap()
            val width = still.width
            val height = still.height
            val source = IntArray(width * height)
            still.getPixels(source, 0, width, 0, 0, width, height)
            StudioLook.entries.associateWith { look ->
                Bitmap.createBitmap(lookPreview(source, width, height, look), width, height, Bitmap.Config.ARGB_8888)
                    .asImageBitmap()
            }
        }
    }
    return result
}
