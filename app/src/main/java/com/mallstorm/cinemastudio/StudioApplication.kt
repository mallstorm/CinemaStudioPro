package com.mallstorm.cinemastudio

import android.app.Application
import android.content.res.Resources
import androidx.annotation.StringRes

class StudioApplication:Application() {
    override fun onCreate(){super.onCreate();StudioStrings.resources=resources}
}
private object StudioStrings {lateinit var resources:Resources}
internal fun uiText(@StringRes id:Int,vararg values:Any?):String =
    if(values.isEmpty())StudioStrings.resources.getString(id) else StudioStrings.resources.getString(id,*values)

internal fun projectModeLabel(mode:String):String = uiText(if(mode=="Фильм")R.string.mode_film else R.string.mode_show)
