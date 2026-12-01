package com.mallstorm.cinemastudio

import android.content.Context
import android.content.SharedPreferences
import androidx.sqlite.db.SupportSQLiteDatabase
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap

internal object StudioTransactions {
    val database=ThreadLocal<SupportSQLiteDatabase?>()
    val notifications=ThreadLocal<MutableList<()->Unit>?>()
}
internal object StudioSettings {
    private val projects=ConcurrentHashMap<String,SharedPreferences>()
    @Volatile private var helper:ProjectStore?=null
    private fun database(context:Context):SupportSQLiteDatabase {
        StudioTransactions.database.get()?.let {return it}
        if(helper==null) synchronized(this){if(helper==null) helper=ProjectStore(context.applicationContext)}
        return requireNotNull(helper).writableDatabase
    }
    fun prefs(context:Context,project:String):SharedPreferences =
        projects.getOrPut(project){SqlPreferences(context.applicationContext,project)}

    fun forget(project:String) { projects.remove(project) }

    fun projectKey(settings:SharedPreferences?):String = (settings as? SqlPreferences)?.project.orEmpty()

    private class SqlPreferences(private val context:Context,val project:String):SharedPreferences {
        private val listeners=java.util.concurrent.CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()
        init {
            database(context).writeTransaction {
                val migrated=rawQuery("SELECT 1 FROM studio_setting WHERE project=? AND name='__migrated'",arrayOf(project)).use {it.moveToFirst()}
                if(!migrated) {
                    val edit=Editor()
                    context.getSharedPreferences("studio_fx_$project",Context.MODE_PRIVATE).all.forEach {(k,v)->edit.values[k]=v}
                    edit.values["__migrated"]=true
                    check(edit.commit())
                }
            }
        }
        private fun decode(type:String,value:String):Any=when(type) {
            "int"->value.toInt(); "long"->value.toLong(); "float"->value.toFloat(); "bool"->value=="true"
            "set"->JSONArray(value).let {a->(0 until a.length()).map {a.getString(it)}.toSet()}
            else->value
        }
        private fun value(key:String?):Any? = database(context).rawQuery(
            "SELECT type,value FROM studio_setting WHERE project=? AND name=?",arrayOf(project,key.orEmpty()),
        ).use {if(it.moveToFirst()) decode(it.getString(0),it.getString(1)) else null}
        override fun getAll():MutableMap<String,*> = database(context).rawQuery(
            "SELECT name,type,value FROM studio_setting WHERE project=?",arrayOf(project),
        ).use {r->buildMap<String,Any>{while(r.moveToNext()) put(r.getString(0),decode(r.getString(1),r.getString(2)))}.toMutableMap()}
        override fun getString(key:String?,defValue:String?):String? = value(key) as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key:String?,defValues:MutableSet<String>?):MutableSet<String>? =
            (value(key) as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key:String?,defValue:Int)=(value(key) as? Number)?.toInt() ?: defValue
        override fun getLong(key:String?,defValue:Long)=(value(key) as? Number)?.toLong() ?: defValue
        override fun getFloat(key:String?,defValue:Float)=(value(key) as? Number)?.toFloat() ?: defValue
        override fun getBoolean(key:String?,defValue:Boolean)=value(key) as? Boolean ?: defValue
        override fun contains(key:String?)=value(key)!=null
        override fun edit():SharedPreferences.Editor=Editor()
        override fun registerOnSharedPreferenceChangeListener(listener:SharedPreferences.OnSharedPreferenceChangeListener?){if(listener!=null)listeners.add(listener)}
        override fun unregisterOnSharedPreferenceChangeListener(listener:SharedPreferences.OnSharedPreferenceChangeListener?){listeners.remove(listener)}
        inner class Editor:SharedPreferences.Editor {
            val values=linkedMapOf<String,Any?>()
            private var clear=false
            override fun putString(key:String?,value:String?)=apply {values[key.orEmpty()]=value}
            override fun putStringSet(key:String?,values:MutableSet<String>?)=apply {this.values[key.orEmpty()]=values?.toSet()}
            override fun putInt(key:String?,value:Int)=apply {values[key.orEmpty()]=value}
            override fun putLong(key:String?,value:Long)=apply {values[key.orEmpty()]=value}
            override fun putFloat(key:String?,value:Float)=apply {require(value.isFinite());values[key.orEmpty()]=value}
            override fun putBoolean(key:String?,value:Boolean)=apply {values[key.orEmpty()]=value}
            override fun remove(key:String?)=apply {values[key.orEmpty()]=null}
            override fun clear()=apply {clear=true}
            override fun apply(){check(commit()){uiText(R.string.ui_6e7ee8b60e28)}}
            override fun commit():Boolean=try {
                database(context).writeTransaction {
                    val changed=if(clear) this@SqlPreferences.all.keys+values.keys else values.keys.toSet()
                    if(clear) execSQL("DELETE FROM studio_setting WHERE project=?",arrayOf(project))
                    values.forEach {(key,value)->
                        if(value==null) execSQL("DELETE FROM studio_setting WHERE project=? AND name=?",arrayOf(project,key))
                        else {
                            val type=when(value){is Int->"int";is Long->"long";is Float->"float";is Boolean->"bool";is Set<*>->"set";else->"string"}
                            val text=if(value is Set<*>) JSONArray(value.toList()).toString() else value.toString()
                            execSQL("INSERT OR REPLACE INTO studio_setting VALUES(?,?,?,?)",arrayOf(project,key,type,text))
                        }
                    }
                    val notify:()->Unit={
                        Handler(Looper.getMainLooper()).post {changed.forEach {key->listeners.forEach {it.onSharedPreferenceChanged(this@SqlPreferences,key)}}}
                        Unit
                    }
                    StudioTransactions.notifications.get()?.add(notify) ?: notify()
                }
                true
            } catch (_:android.database.sqlite.SQLiteException){false}
        }
    }
}
