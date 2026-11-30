package com.mallstorm.cinemastudio

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ProjectDeletionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun deletingAProjectRemovesOnlyItsOwnData() {
        ProjectStore(context).use { store ->
            val keep = store.create("Остаётся", "Фильм")
            val doomed = store.create("Удаляется", "Шоу")
            val title = store.createTitle(doomed.id, "Титр", false, 0, 2_000_000)
            val kept = store.createTitle(keep.id, "Титр", false, 0, 2_000_000)
            store.addScene(doomed.id, "Сцена")
            store.addMarker(doomed.id, 0, "Метка")
            store.setClipParameters(title, mapOf("look" to 2f))
            val folder = File(context.filesDir, "projects/${doomed.id}")
            assertTrue(folder.isDirectory)

            store.deleteProject(doomed.id)

            assertFalse(store.projects().any { it.id == doomed.id })
            assertTrue(store.tracks(doomed.id).isEmpty())
            assertTrue(store.takes(doomed.id).isEmpty())
            assertTrue(store.scenes(doomed.id).isEmpty())
            assertTrue(store.markers(doomed.id).isEmpty())
            assertFalse(folder.exists())
            assertTrue(store.timeline(keep.id).any { it.id == kept })
            store.deleteProject(keep.id)
        }
    }

    @Test fun controlProjectCanBeDeletedAndOpenedAgain() {
        ProjectStore(context).use { store ->
            val first = store.openControlProject()
            store.deleteProject(first.id)
            val again = store.openControlProject()
            assertEquals(first.id, again.id)
            assertTrue(store.timeline(again.id).isNotEmpty())
            StudioSettings.prefs(context, again.id).edit().putLong("cursor", 5L).commit()
            assertEquals(5L, StudioSettings.prefs(context, again.id).getLong("cursor", 0L))
        }
    }
}
