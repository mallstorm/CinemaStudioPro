package com.mallstorm.cinemastudio

internal data class CameraFrame(val left:Float,val top:Float,val width:Float,val height:Float) {
    fun contains(x:Float,y:Float)=x>=left&&y>=top&&x<=left+width&&y<=top+height
}
internal fun cameraFrame(width:Float,height:Float,aspect:Float):CameraFrame {
    require(width>=0 && height>=0 && aspect.isFinite() && aspect>0)
    val w=minOf(width,height*aspect)
    val h=minOf(height,w/aspect)
    return CameraFrame((width-w)/2,(height-h)/2,w,h)
}
