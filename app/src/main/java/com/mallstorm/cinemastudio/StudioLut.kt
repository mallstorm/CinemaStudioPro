package com.mallstorm.cinemastudio

import android.graphics.Color
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.SingleColorLut
import java.io.File
import kotlin.math.roundToInt

@androidx.annotation.OptIn(UnstableApi::class)
internal fun readCubeLut(file:File):SingleColorLut {
    val identity="${file.absolutePath}:${file.length()}:${file.lastModified()}"
    val cube=synchronized(lutCubes) {
        lutCubes[identity] ?: parseCube(file).also {
            lutCubes[identity]=it
            while(lutCubes.size>4)lutCubes.remove(lutCubes.keys.first())
        }
    }
    return SingleColorLut.createFromCube(cube)
}
private val lutCubes=object:LinkedHashMap<String,Array<Array<IntArray>>>(4,.75f,true){}
private fun parseCube(file:File):Array<Array<IntArray>> {
    require(file.length() in 1..8_000_000){uiText(R.string.ui_e681d13fd0de)}
    var size=0
    val colors=ArrayList<Int>()
    file.forEachLine {raw->
        val line=raw.substringBefore('#').trim()
        if(line.isNotEmpty()) {
            val tokens=line.split(Regex("\\s+"))
            when(tokens[0]) {
                "TITLE"->Unit
                "LUT_3D_SIZE"->{require(size==0);size=tokens[1].toInt();require(size in 2..64){uiText(R.string.ui_67d74196e022)}}
                "DOMAIN_MIN"->require(tokens.drop(1).map(String::toFloat)==listOf(0f,0f,0f)){uiText(R.string.ui_cc15064bd8ec)}
                "DOMAIN_MAX"->require(tokens.drop(1).map(String::toFloat)==listOf(1f,1f,1f)){uiText(R.string.ui_e6f8ab563f3a)}
                else->{
                    require(size>0 && tokens.size==3 && colors.size<size*size*size){uiText(R.string.ui_53780cef39a6)}
                    val rgb=tokens.map {it.toFloat().also {v->require(v.isFinite() && v in 0f..1f){uiText(R.string.ui_89f3bd9ea5aa)}}}
                    colors.add(Color.rgb((rgb[0]*255).roundToInt(),(rgb[1]*255).roundToInt(),(rgb[2]*255).roundToInt()))
                }
            }
        }
    }
    require(size>0 && colors.size==size*size*size){uiText(R.string.ui_be3ae09bd973)}
    // .cube stores red fastest; Media3 indexes cube[R][G][B].
    return Array(size){r->Array(size){g->IntArray(size){b->colors[r+size*(g+size*b)]}}}
}
internal fun ProjectStore.setClipLut(id:String,path:String?)=projectCommand(
    readableDatabase.rawQuery("SELECT t.project FROM clip c JOIN track t ON t.id=c.track WHERE c.id=?",arrayOf(id)).use {require(it.moveToFirst());it.getString(0)},id) {
    val project=readableDatabase.rawQuery("SELECT t.project FROM clip c JOIN track t ON t.id=c.track WHERE c.id=? AND t.locked=0",arrayOf(id)).use {require(it.moveToFirst()){uiText(R.string.ui_e8661e1c2377)};it.getString(0)}
    check(StudioSettings.prefs(context,project).edit().putString("lut_$id",path).commit())
    id
}
