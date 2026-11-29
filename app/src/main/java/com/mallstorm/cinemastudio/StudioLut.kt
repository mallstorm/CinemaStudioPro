package com.mallstorm.cinemastudio

import android.graphics.Color
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.SingleColorLut
import java.io.File
import kotlin.math.roundToInt

@androidx.annotation.OptIn(UnstableApi::class)
internal fun readCubeLut(file:File):SingleColorLut {
    require(file.length() in 1..8_000_000){"Размер LUT должен быть не более 8 МБ"}
    var size=0
    val colors=ArrayList<Int>()
    file.forEachLine {raw->
        val line=raw.substringBefore('#').trim()
        if(line.isNotEmpty()) {
            val tokens=line.split(Regex("\\s+"))
            when(tokens[0]) {
                "TITLE"->Unit
                "LUT_3D_SIZE"->{require(size==0);size=tokens[1].toInt();require(size in 2..64){"Поддерживается LUT 3D размером 2–64"}}
                "DOMAIN_MIN"->require(tokens.drop(1).map(String::toFloat)==listOf(0f,0f,0f)){"DOMAIN_MIN должен быть 0 0 0"}
                "DOMAIN_MAX"->require(tokens.drop(1).map(String::toFloat)==listOf(1f,1f,1f)){"DOMAIN_MAX должен быть 1 1 1"}
                else->{
                    require(size>0 && tokens.size==3 && colors.size<size*size*size){"Неверный формат LUT 3D"}
                    val rgb=tokens.map {it.toFloat().also {v->require(v.isFinite() && v in 0f..1f){"LUT содержит значения вне SDR 0–1"}}}
                    colors.add(Color.rgb((rgb[0]*255).roundToInt(),(rgb[1]*255).roundToInt(),(rgb[2]*255).roundToInt()))
                }
            }
        }
    }
    require(size>0 && colors.size==size*size*size){"LUT не содержит полного куба"}
    // .cube stores red fastest; Media3 indexes cube[R][G][B].
    return SingleColorLut.createFromCube(Array(size){r->Array(size){g->IntArray(size){b->colors[r+size*(g+size*b)]}}})
}
internal fun ProjectStore.setClipLut(id:String,path:String?)=projectCommand(
    readableDatabase.rawQuery("SELECT t.project FROM clip c JOIN track t ON t.id=c.track WHERE c.id=?",arrayOf(id)).use {require(it.moveToFirst());it.getString(0)},id) {
    val project=readableDatabase.rawQuery("SELECT t.project FROM clip c JOIN track t ON t.id=c.track WHERE c.id=? AND t.locked=0",arrayOf(id)).use {require(it.moveToFirst()){"Дорожка заблокирована"};it.getString(0)}
    check(StudioSettings.prefs(context,project).edit().putString("lut_$id",path).commit())
    id
}
