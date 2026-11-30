package com.mallstorm.cinemastudio

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase

internal val CLIP_COLOR_PARAMETERS get()=CLIP_PARAMETER_DEFAULTS.keys.toList()

internal fun clipColorValues(settings: SharedPreferences, id: String): List<Float> =
    CLIP_COLOR_PARAMETERS.map {clipParameter(settings,id,it)}

internal data class TimelineHistoryState(val canUndo: Boolean, val canRedo: Boolean)

internal class TimelineEditHistory(private val store: ProjectStore, private val context: Context) {
    private data class Snapshot(
        val clips: List<ProjectStore.TimelineClip>,
        val colors: Map<String, List<Float>>,
        val luts:Map<String,String?>,
    )

    private data class Edit(
        val before: Snapshot,
        val after: Snapshot,
        val beforeSelection: String?,
        val afterSelection: String?,
    )

    private class Commands {
        val undo = mutableListOf<Edit>()
        val redo = mutableListOf<Edit>()
    }

    private val projects = mutableMapOf<String, Commands>()

    @Synchronized
    fun forget(project:String) { projects.remove(project) }

    @Synchronized
    fun command(id:String,operation:SQLiteDatabase.()->String?):String? {
        val project=store.readableDatabase.rawQuery("SELECT t.project FROM clip c JOIN track t ON t.id=c.track WHERE c.id=?",arrayOf(id)).use {
            require(it.moveToFirst()) {uiText(R.string.ui_64eb8e73645c)}
            it.getString(0)
        }
        return projectCommand(project,id,operation)
    }

    @Synchronized
    fun projectCommand(project:String,selection:String?,operation:SQLiteDatabase.()->String?):String? {
        var edit:Edit?=null
        val selected=store.writableDatabase.writeTransaction {
            val before=snapshot(project)
            val afterSelection=operation()
            val after=snapshot(project)
            if(before!=after) edit=Edit(before,after,selection,afterSelection)
            afterSelection
        }
        edit?.let {command->
            val history=projects.getOrPut(project){Commands()}
            if(history.undo.lastOrNull()?.after?.let {it!=command.before}==true ||
               history.redo.lastOrNull()?.before?.let {it!=command.before}==true) history.undo.clear()
            history.redo.clear()
            history.undo.add(command)
        }
        return selected
    }

    @Synchronized
    fun state(project: String): TimelineHistoryState {
        val history = currentCommands(project)
        return TimelineHistoryState(history.undo.isNotEmpty(), history.redo.isNotEmpty())
    }

    @Synchronized
    fun undo(project: String): String? {
        val history = currentCommands(project)
        val edit = history.undo.lastOrNull() ?: error(uiText(R.string.ui_e44ce76a76a4))
        restore(project, edit.after, edit.before)
        history.undo.removeAt(history.undo.lastIndex)
        history.redo.add(edit)
        return edit.beforeSelection
    }

    @Synchronized
    fun redo(project: String): String? {
        val history = currentCommands(project)
        val edit = history.redo.lastOrNull() ?: error(uiText(R.string.ui_843f271c3d06))
        restore(project, edit.before, edit.after)
        history.redo.removeAt(history.redo.lastIndex)
        history.undo.add(edit)
        return edit.afterSelection
    }

    private fun currentCommands(project: String): Commands {
        val history = projects.getOrPut(project) { Commands() }
        val current = snapshot(project)
        if (history.undo.lastOrNull()?.after?.let { it != current } == true ||
            history.redo.lastOrNull()?.before?.let { it != current } == true) {
            history.undo.clear()
            history.redo.clear()
        }
        return history
    }

    private fun snapshot(project: String): Snapshot {
        val clips = store.timeline(project).sortedBy { it.id }
        val settings = StudioSettings.prefs(context, project)
        return Snapshot(clips, clips.associate { it.id to clipColorValues(settings, it.id) },clips.associate {it.id to settings.getString("lut_${it.id}",null)})
    }

    private fun restore(project: String, expected: Snapshot, target: Snapshot) {
        store.writableDatabase.writeTransaction {
            require(snapshot(project) == expected) { uiText(R.string.ui_98c2639ebca1) }
            val previous = expected.clips.associateBy { it.id }
            val restored = target.clips.associateBy { it.id }
            val changed = (previous.keys + restored.keys).filter { previous[it] != restored[it] || expected.colors[it]!=target.colors[it] || expected.luts[it]!=target.luts[it] }
            val affectedTracks = changed.flatMap { listOfNotNull(previous[it]?.track, restored[it]?.track) }.toSet()
            val tracks = store.tracks(project).associateBy { it.id }
            require(affectedTracks.all { tracks[it]?.locked == false }) {
                uiText(R.string.ui_8e0a76a6a2b6)
            }
            val sources = store.takes(project).map { it.id }.toSet()
            require(target.clips.all { it.source in sources && it.track in tracks }) {
                uiText(R.string.ui_2619791002f6)
            }
            execSQL("DELETE FROM clip WHERE track IN (SELECT id FROM track WHERE project=?)", arrayOf(project))
            val preferences=StudioSettings.prefs(context,project).edit()
            target.colors.forEach {(id,values)->
                CLIP_COLOR_PARAMETERS.forEachIndexed {index,key->preferences.putFloat("${key}_$id",values[index])}
            }
            target.luts.forEach {(id,path)->preferences.putString("lut_$id",path)}
            check(preferences.commit())
            target.clips.forEach { clip ->
                execSQL(
                    "INSERT INTO clip(id,source,track,start,duration,offset,fadeIn,fadeOut,linkGroup,embeddedAudio) VALUES(?,?,?,?,?,?,?,?,?,?)",
                    arrayOf(clip.id, clip.source, clip.track, clip.start, clip.duration, clip.offset,
                        clip.fadeInUs, clip.fadeOutUs, clip.linkGroup, if (clip.embeddedAudio) 1 else 0),
                )
            }
        }
    }
}
