package com.mallstorm.cinemastudio

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class TimelineEditTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun filmDefaultsToTwentyFourAndSavedFrameRateIsUsedByPreview() {
        ProjectStore(context).use { store ->
            val film = store.create("Частота фильма", "Фильм")
            val show = store.create("Частота шоу", "Шоу")
            val settings = StudioSettings.prefs(context, film.id)
            assertEquals(24, projectFrameRate(settings, film.mode))
            assertEquals(30, projectFrameRate(StudioSettings.prefs(context, show.id), show.mode))
            settings.edit().putInt("export_fps", 25).commit()
            assertEquals(25, projectFrameRate(settings, film.mode))
            assertEquals(25, projectPreviewFormat(settings, film.mode).fps)
        }
    }

    @Test
    fun splitAndJoinKeepLinkedAudioColorAndOuterFadesAndSupportUndoRedo() {
        ProjectStore(context).use { store ->
            val project = store.create("Склейка и история", "Фильм")
            val take = record(store, project)
            val track = store.videoTracks(project.id).first().first
            val settings = StudioSettings.prefs(context, project.id)
            settings.edit().putFloat("brightness_${take.id}", .3f).commit()
            store.editClip(take.id, track, 1_000_000, 0, 5_000_000,
                fadeInUs = 500_000, fadeOutUs = 750_000)
            val original = store.timeline(project.id).sortedBy { it.id }
            store.split(take.id, 3_000_000)
            val divided = store.timeline(project.id).sortedBy { it.id }
            assertEquals(4, divided.size)
            divided.filter { it.track == track }.forEach {
                assertEquals(.3f, settings.getFloat("brightness_${it.id}", 0f), .0001f)
            }
            assertEquals(take.id, store.joinClips(take.id))
            assertEquals(original, store.timeline(project.id).sortedBy { it.id })
            store.undoEdit(project.id)
            assertEquals(divided, store.timeline(project.id).sortedBy { it.id })
            store.redoEdit(project.id)
            assertEquals(original, store.timeline(project.id).sortedBy { it.id })
            store.undoEdit(project.id)
            store.undoEdit(project.id)
            assertEquals(original, store.timeline(project.id).sortedBy { it.id })
            store.redoEdit(project.id)
            store.redoEdit(project.id)
            assertEquals(original, store.timeline(project.id).sortedBy { it.id })
            assertEquals(1, store.takes(project.id).size)
        }
    }

    @Test
    fun joinRejectsDifferentEffectsInternalFadesGapsAndLockedAudioAtomically() {
        ProjectStore(context).use { store ->
            val project = store.create("Защита склейки", "Фильм")
            val take = record(store, project)
            val track = store.videoTracks(project.id).first().first
            store.split(take.id, 3_000_000)
            val right = store.timeline(project.id).single { it.track == track && it.start == 3_000_000L }
            val settings = StudioSettings.prefs(context, project.id)
            settings.edit().putFloat("contrast_${right.id}", .4f).commit()
            rejectJoin(store, project, take.id)
            settings.edit().remove("contrast_${right.id}").commit()
            store.editClip(right.id, track, right.start, right.offset, right.duration, fadeInUs = 200_000)
            rejectJoin(store, project, take.id)
            store.editClip(right.id, track, right.start, right.offset, right.duration)
            val sound = store.timeline(project.id).first { it.track != track }.track
            store.lockTrack(sound, true)
            rejectJoin(store, project, take.id)
            store.lockTrack(sound, false)
            store.editClip(right.id, track, right.start + 500_000, right.offset, right.duration)
            rejectJoin(store, project, take.id)
        }
    }

    @Test
    fun duplicateToAnotherTrackCopiesColorAndHistoryHonorsAudioLocks() {
        ProjectStore(context).use { store ->
            val project = store.create("Копия и блокировки", "Фильм")
            val take = record(store, project)
            val settings = StudioSettings.prefs(context, project.id)
            settings.edit().putFloat("saturation_${take.id}", -.2f).commit()
            val otherTrack = store.videoTracks(project.id)[1].first
            val copy = store.editClip(take.id, otherTrack, 6_500_000, 0, 5_000_000, duplicate = true)
            assertEquals(-.2f, settings.getFloat("saturation_$copy", 0f), .0001f)
            val duplicated = store.timeline(project.id).sortedBy { it.id }
            assertEquals(4, duplicated.size)
            store.undoEdit(project.id)
            assertEquals(2, store.timeline(project.id).size)
            store.redoEdit(project.id)
            assertEquals(duplicated, store.timeline(project.id).sortedBy { it.id })
            val audio = duplicated.first { it.linkGroup == duplicated.first { it.id == copy }.linkGroup && it.id != copy }
            store.lockTrack(audio.track, true)
            assertThrows(IllegalArgumentException::class.java) { store.undoEdit(project.id) }
            assertEquals(duplicated, store.timeline(project.id).sortedBy { it.id })
            store.lockTrack(audio.track, false)
            store.undoEdit(project.id)
            assertEquals(2, store.timeline(project.id).size)
            assertEquals(1, store.takes(project.id).size)
        }
    }

    @Test
    fun newTakesInvalidateOldUndoCommandsWithoutRemovingAnyMedia() {
        ProjectStore(context).use { store ->
            val project = store.create("История после съёмки", "Фильм")
            val take = record(store, project)
            store.split(take.id, 3_000_000)
            assertTrue(store.historyState(project.id).canUndo)
            record(store, project)
            val current = store.timeline(project.id)
            assertEquals(6, current.size)
            assertFalse(store.historyState(project.id).canUndo)
            assertThrows(IllegalStateException::class.java) { store.undoEdit(project.id) }
            assertEquals(current, store.timeline(project.id))
            assertEquals(2, store.takes(project.id).size)
            val other = store.create("Другой проект", "Фильм")
            assertFalse(store.historyState(other.id).canUndo)
            assertFalse(store.historyState(other.id).canRedo)
        }
    }

    private fun record(store: ProjectStore, project: Project): Take {
        val pending = store.reserveTake(project.id, TakeDestination(store.videoTracks(project.id).first().first))
        createTestRecording(context, pending.file)
        val result = store.finishTake(pending)
        assertEquals(TakePlacement.TIMELINE, result.placement)
        return requireNotNull(result.take)
    }

    private fun rejectJoin(store: ProjectStore, project: Project, id: String) {
        val before = store.timeline(project.id).sortedBy { it.id }
        assertThrows(IllegalArgumentException::class.java) { store.joinClips(id) }
        assertEquals(before, store.timeline(project.id).sortedBy { it.id })
    }
}
