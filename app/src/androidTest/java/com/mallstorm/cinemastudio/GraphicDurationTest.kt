package com.mallstorm.cinemastudio

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

/** E11/E17: a still graphic has no source length, so it can be stretched, split and joined. */
class GraphicDurationTest {
    @Test fun titleCanOutgrowItsFirstLengthAndSurviveSplitJoinAndUndo() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ProjectStore(context).use { store ->
            val project = store.create("Длительность титра", "Шоу")
            val id = store.createTitle(project.id, "Ведущий", true, 0L, 2_000_000L, null)
            fun lengths() = store.timeline(project.id).sortedBy { it.start }.map { it.duration }
            val track = store.timeline(project.id).single().track
            store.editClip(id, track, 0L, 0L, 12_000_000L)
            assertEquals(listOf(12_000_000L), lengths())
            store.split(id, 7_000_000L)
            assertEquals(listOf(7_000_000L, 5_000_000L), lengths())
            val right = store.timeline(project.id).maxBy { it.start }
            store.editClip(right.id, track, right.start, right.offset, 20_000_000L)
            assertEquals(listOf(7_000_000L, 20_000_000L), lengths())
            store.joinClips(id)
            assertEquals(listOf(27_000_000L), lengths())
            store.undoEdit(project.id)
            assertEquals(listOf(7_000_000L, 20_000_000L), lengths())
            store.redoEdit(project.id)
            assertEquals(listOf(27_000_000L), lengths())
        }
    }
}
