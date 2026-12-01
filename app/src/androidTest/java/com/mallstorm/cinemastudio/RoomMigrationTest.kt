package com.mallstorm.cinemastudio

import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Databases written by earlier builds must open under Room with every row, value and order intact. */
class RoomMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "room-migration-test.db"
    private val file get() = context.getDatabasePath(name)

    @Before fun clean() {
        StudioDatabase.release(name)
        context.deleteDatabase(name)
        roomBackupFile(file).delete()
    }

    @After fun remove() = clean()

    /** Exactly the statements the previous SQLiteOpenHelper used to create version 7. */
    private val version7 = listOf(
        "CREATE TABLE project(id TEXT PRIMARY KEY,name TEXT NOT NULL,mode TEXT NOT NULL)",
        "CREATE TABLE track(id TEXT PRIMARY KEY,project TEXT NOT NULL,name TEXT NOT NULL,kind TEXT NOT NULL,locked INTEGER NOT NULL DEFAULT 0,placement TEXT NOT NULL DEFAULT 'full')",
        "CREATE TABLE source(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,duration INTEGER NOT NULL,audioDuration INTEGER NOT NULL DEFAULT 0)",
        "CREATE TABLE clip(id TEXT PRIMARY KEY,source TEXT NOT NULL,track TEXT NOT NULL,start INTEGER NOT NULL,duration INTEGER NOT NULL,offset INTEGER NOT NULL DEFAULT 0,fadeIn INTEGER NOT NULL DEFAULT 0,fadeOut INTEGER NOT NULL DEFAULT 0,linkGroup TEXT,embeddedAudio INTEGER NOT NULL DEFAULT 1)",
        "CREATE TABLE pending_take(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,videoTrack TEXT,atUs INTEGER)",
        "ALTER TABLE track ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE track ADD COLUMN sortIndex INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE pending_take ADD COLUMN info TEXT NOT NULL DEFAULT '{}'",
        "CREATE TABLE scene(id TEXT PRIMARY KEY,project TEXT NOT NULL,name TEXT NOT NULL,position INTEGER NOT NULL)",
        "CREATE TABLE take_info(source TEXT PRIMARY KEY,scene TEXT NOT NULL DEFAULT '',number INTEGER NOT NULL DEFAULT 1,good INTEGER NOT NULL DEFAULT 0,metadata TEXT NOT NULL DEFAULT '{}')",
        "CREATE TABLE studio_setting(project TEXT NOT NULL,name TEXT NOT NULL,type TEXT NOT NULL,value TEXT NOT NULL,PRIMARY KEY(project,name))",
        "CREATE TABLE export_job(id TEXT PRIMARY KEY,project TEXT NOT NULL,state TEXT NOT NULL,path TEXT NOT NULL,created INTEGER NOT NULL)",
        "CREATE TABLE marker(id TEXT PRIMARY KEY,project TEXT NOT NULL,timeUs INTEGER NOT NULL,name TEXT NOT NULL)",
        "CREATE TABLE pending_pcm(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,cursorUs INTEGER NOT NULL)",
    )

    private val rows = listOf(
        // Identifiers deliberately sort differently from the order of insertion.
        "INSERT INTO project(rowid,id,name,mode) VALUES(3,'z','Первый','Фильм')",
        "INSERT INTO project(rowid,id,name,mode) VALUES(9,'a','Второй','Шоу')",
        "INSERT INTO track VALUES('t','z','План','video',1,'topLeft',1,4)",
        "INSERT INTO source VALUES('s','z','/data/take.mp4',9000000000,8999000000)",
        "INSERT INTO clip VALUES('c','s','t',5000000000,3000000,100,200,300,'link',0)",
        "INSERT INTO pending_take VALUES('pt','z','/data/pending.mp4',NULL,NULL,'{\"a\":1}')",
        "INSERT INTO scene VALUES('sc','z','Сцена',2)",
        "INSERT INTO take_info VALUES('s','sc',7,1,'{\"b\":2}')",
        "INSERT INTO studio_setting VALUES('z','__migrated','bool','true')",
        "INSERT INTO studio_setting VALUES('z','look_c','float','2.0')",
        "INSERT INTO export_job VALUES('e','z','done','{}',123456789012)",
        "INSERT INTO marker VALUES('m','z',42,'Метка')",
        "INSERT INTO pending_pcm VALUES('pc','z','/data/voice.wav',55)",
    )

    private val tables = listOf("project", "track", "source", "clip", "pending_take", "scene", "take_info",
        "studio_setting", "export_job", "marker", "pending_pcm")

    private fun legacy(version: Int, statements: List<String>) {
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            statements.forEach(db::execSQL)
            db.version = version
        }
    }

    /** Every row of a table with its rowid and named values. */
    private fun dump(query: (String) -> android.database.Cursor, table: String): List<Map<String, String?>> =
        query("SELECT rowid AS _row,* FROM $table ORDER BY rowid").use { cursor ->
            buildList {
                while (cursor.moveToNext()) add((0 until cursor.columnCount).associate {
                    cursor.getColumnName(it) to cursor.getString(it)
                })
            }
        }

    @Test fun versionSevenKeepsEveryRowAndLeavesABackup() {
        legacy(7, version7 + rows)
        val before = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            tables.associateWith { table -> dump({ db.rawQuery(it, null) }, table) }
        }
        ProjectStore(context, name).use { store ->
            val db = store.writableDatabase
            assertEquals(STUDIO_SCHEMA_VERSION, db.version)
            tables.forEach { table -> assertEquals(table, before.getValue(table), dump({ db.query(it) }, table)) }
            assertEquals(listOf("a", "z"), store.projects().map { it.id })
            // Statements that rely on column defaults and positions still work.
            db.execSQL("INSERT INTO clip(id,source,track,start,duration) VALUES('n','s','t',1,2)")
            db.execSQL("INSERT INTO marker VALUES('m2','z',1,'Ещё')")
            db.query("SELECT offset,fadeIn,embeddedAudio,linkGroup FROM clip WHERE id='n'").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0)); assertEquals(0, it.getInt(1)); assertEquals(1, it.getInt(2))
                assertTrue(it.isNull(3))
            }
        }
        SQLiteDatabase.openDatabase(roomBackupFile(file).path, null, SQLiteDatabase.OPEN_READONLY).use { backup ->
            assertEquals(7, backup.version)
            tables.forEach { table -> assertEquals(table, before.getValue(table), dump({ backup.rawQuery(it, null) }, table)) }
        }
        // A second start opens the migrated file and keeps the first backup.
        StudioDatabase.release(name)
        ProjectStore(context, name).use { assertEquals(2, it.projects().size) }
    }

    @Test fun versionOneIsCarriedThroughEveryStep() {
        legacy(1, listOf(
            "CREATE TABLE project(id TEXT PRIMARY KEY,name TEXT NOT NULL,mode TEXT NOT NULL)",
            "CREATE TABLE track(id TEXT PRIMARY KEY,project TEXT NOT NULL,name TEXT NOT NULL,kind TEXT NOT NULL,locked INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE source(id TEXT PRIMARY KEY,project TEXT NOT NULL,path TEXT NOT NULL,duration INTEGER NOT NULL)",
            "CREATE TABLE clip(id TEXT PRIMARY KEY,source TEXT NOT NULL,track TEXT NOT NULL,start INTEGER NOT NULL,duration INTEGER NOT NULL)",
            "INSERT INTO project VALUES('p','Старый проект','Фильм')",
            "INSERT INTO track(id,project,name,kind) VALUES('t','p','План','video')",
            "INSERT INTO source VALUES('s','p','/data/old.mp4',10)",
            "INSERT INTO clip VALUES('c','s','t',2,8)",
        ))
        ProjectStore(context, name).use { store ->
            assertEquals("Старый проект", store.projects().single().name)
            val clip = store.timeline("p").single()
            assertEquals(8L, clip.duration)
            assertEquals(0L, clip.offset)
            assertEquals("full", store.tracks("p").single().placement.key)
            assertTrue(store.markers("p").isEmpty())
        }
    }

    @Test fun freshDatabaseNeedsNoBackup() {
        ProjectStore(context, name).use { assertTrue(it.projects().isEmpty()) }
        assertFalse(roomBackupFile(file).exists())
    }
}
