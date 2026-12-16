package com.stanaudio.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stanaudio.app.editor.EditorViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Project management and undo/redo through the real view model, engine and storage (TRD 4.1). */
@RunWith(AndroidJUnit4::class)
class EditorViewModelTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var vm: EditorViewModel

    private fun <T> main(block: () -> T): T {
        var result: T? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!main(condition)) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for: $what" }
            Thread.sleep(20)
        }
    }

    @Before
    fun setUp() {
        File(app.filesDir, "projects").deleteRecursively()
        vm = main { EditorViewModel(app) }
        await("project list") { vm.projects.value != null }
    }

    @After
    fun tearDown() {
        main { vm.closeProject() }
        await("closed") { vm.project.value == null }
    }

    @Test
    fun createEditUndoRedoAndReopen() {
        assertEquals("Project 1", main { vm.nextProjectName() })
        main { vm.createProject("Test A") }
        await("opened") { vm.project.value?.name == "Test A" }
        assertEquals(1, vm.project.value!!.tracks.size)
        assertFalse(vm.history.value.first)

        main { vm.addTrack() }
        await("track added") { vm.project.value!!.tracks.size == 2 }
        main { repeat(20) { vm.setTrackGain(vm.project.value!!.tracks[0].id, -it.toDouble()) } }
        await("gain set") { vm.project.value!!.tracks[0].gainDb == -19.0 }

        main { vm.undo() } // the whole fader move is one step
        await("gain undone") { vm.project.value!!.tracks[0].gainDb == 0.0 }
        assertEquals(2, vm.project.value!!.tracks.size)
        main { vm.undo() }
        await("track undone") { vm.project.value!!.tracks.size == 1 }
        assertFalse(vm.history.value.first)
        main { vm.redo() }
        await("track redone") { vm.project.value!!.tracks.size == 2 }

        main { vm.renameProject(vm.project.value!!.id, "Renamed") }
        await("renamed") { vm.project.value!!.name == "Renamed" }

        main { vm.closeProject() }
        await("back to list") { vm.project.value == null && vm.projects.value?.singleOrNull()?.name == "Renamed" }
        val summary = vm.projects.value!!.single()
        assertEquals(2, summary.trackCount)

        main { vm.openProject(summary.id) }
        await("reopened") { vm.project.value?.id == summary.id }
        assertEquals(2, vm.project.value!!.tracks.size)
        assertFalse("history starts fresh", vm.history.value.first)
    }

    @Test
    fun duplicateRenameAndDeleteFromTheList() {
        main { vm.createProject("Song") }
        await("opened") { vm.project.value?.name == "Song" }
        main { vm.closeProject() }
        await("listed") { vm.project.value == null && vm.projects.value?.size == 1 }
        val id = vm.projects.value!!.single().id

        main { vm.duplicateProject(id) }
        await("duplicated") { vm.projects.value?.size == 2 }
        assertTrue(vm.projects.value!!.any { it.name == "Song (copy)" })

        main { vm.renameProject(id, "Song v2") }
        await("renamed") { vm.projects.value!!.any { it.name == "Song v2" } }

        main { vm.deleteProject(id) }
        await("deleted") { vm.projects.value?.size == 1 }
        assertEquals("Song (copy)", vm.projects.value!!.single().name)
        assertFalse(File(app.filesDir, "projects/$id").exists())
    }

    @Test
    fun deletingTracksKeepsAtLeastOne() {
        main { vm.createProject("Tracks") }
        await("opened") { vm.project.value != null }
        main { vm.addTrack() }
        await("two tracks") { vm.project.value!!.tracks.size == 2 }
        val (first, second) = vm.project.value!!.tracks
        main { vm.renameTrack(second.id, "Vocals") }
        await("renamed") { vm.project.value!!.tracks[1].name == "Vocals" }
        main { vm.deleteTrack(first.id) }
        await("deleted") { vm.project.value!!.tracks.size == 1 }
        main { vm.deleteTrack(second.id) } // the last track stays
        Thread.sleep(200)
        assertEquals(listOf("Vocals"), vm.project.value!!.tracks.map { it.name })
        main { vm.undo() }
        await("delete undone") { vm.project.value!!.tracks.size == 2 }
    }
}
