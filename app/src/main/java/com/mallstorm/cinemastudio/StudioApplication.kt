package com.mallstorm.cinemastudio

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes

class StudioApplication:Application() {
    override fun onCreate(){super.onCreate();StudioStrings.context=this}
}
private object StudioStrings {lateinit var context:Context}
internal fun uiText(@StringRes id:Int,vararg values:Any?):String =
    if(values.isEmpty())StudioStrings.context.getString(id) else StudioStrings.context.getString(id,*values)

internal fun projectModeLabel(mode:String):String = uiText(if(mode=="Фильм")R.string.mode_film else R.string.mode_show)
