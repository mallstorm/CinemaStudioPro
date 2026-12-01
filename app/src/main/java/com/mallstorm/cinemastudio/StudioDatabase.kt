package com.mallstorm.cinemastudio

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// Field order is the column order: several statements insert by position.

@Entity(tableName = "project")
internal data class ProjectRow(@PrimaryKey val id: String, val name: String, val mode: String)

@Entity(tableName = "track")
internal data class TrackRow(
    @PrimaryKey val id: String, val project: String, val name: String, val kind: String,
    @ColumnInfo(defaultValue = "0") val locked: Int,
    @ColumnInfo(defaultValue = "'full'") val placement: String,
    @ColumnInfo(defaultValue = "0") val hidden: Int,
    @ColumnInfo(defaultValue = "0") val sortIndex: Int,
)

@Entity(tableName = "source")
internal data class SourceRow(
    @PrimaryKey val id: String, val project: String, val path: String, val duration: Long,
    @ColumnInfo(defaultValue = "0") val audioDuration: Long,
)

@Entity(tableName = "clip")
internal data class ClipRow(
    @PrimaryKey val id: String, val source: String, val track: String, val start: Long, val duration: Long,
    @ColumnInfo(defaultValue = "0") val offset: Long,
    @ColumnInfo(defaultValue = "0") val fadeIn: Long,
    @ColumnInfo(defaultValue = "0") val fadeOut: Long,
    val linkGroup: String?,
    @ColumnInfo(defaultValue = "1") val embeddedAudio: Int,
)

@Entity(tableName = "pending_take")
internal data class PendingTakeRow(
    @PrimaryKey val id: String, val project: String, val path: String, val videoTrack: String?, val atUs: Long?,
    @ColumnInfo(defaultValue = "'{}'") val info: String,
)

@Entity(tableName = "scene")
internal data class SceneRow(@PrimaryKey val id: String, val project: String, val name: String, val position: Int)

@Entity(tableName = "take_info")
internal data class TakeInfoRow(
    @PrimaryKey val source: String,
    @ColumnInfo(defaultValue = "''") val scene: String,
    @ColumnInfo(defaultValue = "1") val number: Int,
    @ColumnInfo(defaultValue = "0") val good: Int,
    @ColumnInfo(defaultValue = "'{}'") val metadata: String,
)

@Entity(tableName = "studio_setting", primaryKeys = ["project", "name"])
internal data class SettingRow(val project: String, val name: String, val type: String, val value: String)

@Entity(tableName = "export_job")
internal data class ExportJobRow(
    @PrimaryKey val id: String, val project: String, val state: String, val path: String, val created: Long,
)

@Entity(tableName = "marker")
internal data class MarkerRow(@PrimaryKey val id: String, val project: String, val timeUs: Long, val name: String)

@Entity(tableName = "pending_pcm")
internal data class PendingPcmRow(@PrimaryKey val id: String, val project: String, val path: String, val cursorUs: Long)

/**
 * Room owns the schema and its migrations. The existing queries run on Room's connection and move
 * to typed DAOs one part at a time.
 */
@Database(
    entities = [ProjectRow::class, TrackRow::class, SourceRow::class, ClipRow::class, PendingTakeRow::class,
        SceneRow::class, TakeInfoRow::class, SettingRow::class, ExportJobRow::class, MarkerRow::class,
        PendingPcmRow::class],
    version = STUDIO_SCHEMA_VERSION,
    exportSchema = false,
)
internal abstract class StudioDatabase : RoomDatabase() {
    companion object {
        private val open = ConcurrentHashMap<String, StudioDatabase>()

        /** One connection per database file for the whole process. */
        @Synchronized
        fun get(context: Context, name: String): StudioDatabase = open.getOrPut(name) {
            val application = context.applicationContext
            backUpBeforeRoom(application.getDatabasePath(name))
            Room.databaseBuilder(application, StudioDatabase::class.java, name)
                .addMigrations(*STUDIO_MIGRATIONS)
                // Same journal as before, so the backup and the file stay self-contained.
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                // Debt of this stage: the screens still read synchronously.
                .allowMainThreadQueries()
                .build()
        }

        @Synchronized
        fun release(name: String) { open.remove(name)?.close() }
    }
}

internal const val STUDIO_SCHEMA_VERSION = 8

internal fun roomBackupFile(database: File) = File(database.parentFile, database.name + ".before-room")

/** Keeps one untouched copy of the last pre-Room database; it is never overwritten. */
private fun backUpBeforeRoom(database: File) {
    val backup = roomBackupFile(database)
    if (!database.isFile || backup.exists()) return
    // Opening it first lets SQLite finish an interrupted transaction before the copy.
    val version = SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READWRITE)
        .use { it.version }
    if (version !in 1 until STUDIO_SCHEMA_VERSION) return
    val partial = File(backup.path + ".partial")
    database.copyTo(partial, overwrite = true)
    check(partial.renameTo(backup))
}

internal fun SupportSQLiteDatabase.rawQuery(sql: String, arguments: Array<out Any?>?): Cursor =
    if (arguments == null) query(sql) else query(sql, arguments)

private fun migration(from: Int, steps: SupportSQLiteDatabase.() -> Unit) = object : Migration(from, from + 1) {
    override fun migrate(db: SupportSQLiteDatabase) = db.steps()
}

private val STUDIO_MIGRATIONS = arrayOf(
    migration(1) { execSQL("ALTER TABLE clip ADD COLUMN offset INTEGER NOT NULL DEFAULT 0") },
    migration(2) {
        execSQL("ALTER TABLE track ADD COLUMN placement TEXT NOT NULL DEFAULT 'full'")
        execSQL("ALTER TABLE clip ADD COLUMN fadeIn INTEGER NOT NULL DEFAULT 0")
        execSQL("ALTER TABLE clip ADD COLUMN fadeOut INTEGER NOT NULL DEFAULT 0")
    },
    migration(3) {
        execSQL("ALTER TABLE source ADD COLUMN audioDuration INTEGER NOT NULL DEFAULT 0")
        execSQL("ALTER TABLE clip ADD COLUMN linkGroup TEXT")
        execSQL("ALTER TABLE clip ADD COLUMN embeddedAudio INTEGER NOT NULL DEFAULT 1")
        execSQL("CREATE TABLE pending_take(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,videoTrack TEXT,atUs INTEGER)")
    },
    migration(4) { createStudioFeatures(this) },
    migration(5) { createMarkers(this) },
    migration(6) { createPcmJournal(this) },
    migration(7) { moveToRoomSchema(this) },
)

/**
 * Rebuilds every table in Room's form. Rows are copied together with their rowid, which fixes
 * the order of projects, takes, tracks and markers.
 */
private fun moveToRoomSchema(db: SupportSQLiteDatabase) {
    fun rebuild(table: String, key: String, columns: List<Pair<String, String>>) {
        val definition = columns.joinToString { (name, type) -> "`$name` $type" }
        val names = columns.joinToString { "`${it.first}`" }
        db.execSQL("CREATE TABLE `${table}_room` ($definition, PRIMARY KEY($key))")
        db.execSQL("INSERT INTO `${table}_room` (rowid, $names) SELECT rowid, $names FROM `$table`")
        db.execSQL("DROP TABLE `$table`")
        db.execSQL("ALTER TABLE `${table}_room` RENAME TO `$table`")
    }
    val text = "TEXT NOT NULL"
    val long = "INTEGER NOT NULL"
    rebuild("project", "`id`", listOf("id" to text, "name" to text, "mode" to text))
    rebuild("track", "`id`", listOf("id" to text, "project" to text, "name" to text, "kind" to text,
        "locked" to "$long DEFAULT 0", "placement" to "$text DEFAULT 'full'",
        "hidden" to "$long DEFAULT 0", "sortIndex" to "$long DEFAULT 0"))
    rebuild("source", "`id`", listOf("id" to text, "project" to text, "path" to text, "duration" to long,
        "audioDuration" to "$long DEFAULT 0"))
    rebuild("clip", "`id`", listOf("id" to text, "source" to text, "track" to text, "start" to long,
        "duration" to long, "offset" to "$long DEFAULT 0", "fadeIn" to "$long DEFAULT 0",
        "fadeOut" to "$long DEFAULT 0", "linkGroup" to "TEXT", "embeddedAudio" to "$long DEFAULT 1"))
    rebuild("pending_take", "`id`", listOf("id" to text, "project" to text, "path" to text,
        "videoTrack" to "TEXT", "atUs" to "INTEGER", "info" to "$text DEFAULT '{}'"))
    rebuild("scene", "`id`", listOf("id" to text, "project" to text, "name" to text, "position" to long))
    rebuild("take_info", "`source`", listOf("source" to text, "scene" to "$text DEFAULT ''",
        "number" to "$long DEFAULT 1", "good" to "$long DEFAULT 0", "metadata" to "$text DEFAULT '{}'"))
    rebuild("studio_setting", "`project`, `name`", listOf("project" to text, "name" to text,
        "type" to text, "value" to text))
    rebuild("export_job", "`id`", listOf("id" to text, "project" to text, "state" to text,
        "path" to text, "created" to long))
    rebuild("marker", "`id`", listOf("id" to text, "project" to text, "timeUs" to long, "name" to text))
    rebuild("pending_pcm", "`id`", listOf("id" to text, "project" to text, "path" to text, "cursorUs" to long))
}
