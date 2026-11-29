package com.mallstorm.cinemastudio

import android.media.MediaMetadataRetriever
import java.io.File

internal fun displayFrameSize(width:Int,height:Int,rotation:Int):FrameSize {
    require(width>0 && height>0)
    val angle=((rotation%360)+360)%360
    require(angle%90==0)
    return if(angle==90||angle==270)FrameSize(height,width)else FrameSize(width,height)
}
internal fun readVideoDisplaySize(file:File):FrameSize {
    val reader=MediaMetadataRetriever()
    return try {
        reader.setDataSource(file.absolutePath)
        val width=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
        val height=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
        require(width!=null&&height!=null){uiText(R.string.video_dimensions_unavailable)}
        val rotation=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        displayFrameSize(width,height,rotation)
    }finally {reader.release()}
}
