package com.stanaudio.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectSessionTest {

    @get:Rule val tmp = TemporaryFolder()

    private val start = Project(
        id = "p", name = "P", createdAt = "", updatedAt = "",
        tracks = listOf(Track("t1", "T1"), Track("t2", "T2", clips = listOf(Clip("c", "a", 0, lengthFrames = 10)))),
        assets = listOf(Asset("a", "a", "h", 100, "assets/a.wav"), Asset("unused", "u", "h2", 100, "assets/unused.wav")),
    )

    @Test
    fun undoRedoRoundTrip() {
        val s = ProjectSession(start)
        assertFalse(s.canUndo)
        s.edit { ProjectEditor.setTrackMute(it, "t1", true) }
        s.edit { ProjectEditor.renameTrack(it, "t1", "Drums") }
        assertEquals("Drums", s.project.tracks[0].name)
        assertEquals("T1", s.undo()!!.tracks[0].name)
        assertTrue(s.project.tracks[0].mute)
        assertEquals(start, s.undo())
        assertNull(s.undo())
        assertEquals("Drums", s.redo().let { s.redo() }!!.tracks[0].name)
        assertNull(s.redo())
    }

    @Test
    fun newEditClearsRedo() {
        val s = ProjectSession(start)
        s.edit { ProjectEditor.setTrackMute(it, "t1", true) }
        s.undo()
        assertTrue(s.canRedo)
        s.edit { ProjectEditor.setTrackSolo(it, "t1", true) }
        assertFalse(s.canRedo)
    }

    @Test
    fun noOpEditsAreNotRecorded() {
        val s = ProjectSession(start)
        assertNull(s.edit { it })
        assertNull(s.edit { ProjectEditor.renameTrack(it, "t1", "   ") })
        assertFalse(s.canUndo)
    }

    @Test
    fun continuousControlsCoalesceIntoOneStep() {
        val s = ProjectSession(start)
        var t = 1_000L
        for (db in -1 downTo -20) s.edit("trackGain:t1", t++ * 10) { ProjectEditor.setTrackGain(it, "t1", db.toDouble()) }
        assertEquals(1, s.undoDepth)
        // Another control, or the same one after a pause, starts a new step.
        s.edit("trackPan:t1", t * 10) { ProjectEditor.setTrackPan(it, "t1", 0.5) }
        s.edit("trackGain:t1", t * 10 + 5_000) { ProjectEditor.setTrackGain(it, "t1", 3.0) }
        assertEquals(3, s.undoDepth)
        s.undo(); s.undo()
        assertEquals(-20.0, s.project.tracks[0].gainDb, 0.0)
        assertEquals(start, s.undo())
    }

    @Test
    fun historyIsLimited() {
        val s = ProjectSession(start, limit = 50)
        for (i in 1..80) s.edit { ProjectEditor.setTrackGain(it, "t1", -i.toDouble()) }
        assertEquals(50, s.undoDepth)
        repeat(50) { s.undo() }
        assertEquals(-30.0, s.project.tracks[0].gainDb, 0.0) // the oldest 30 steps were dropped
    }

    @Test
    fun trackDeleteRenameAndAssetPruning() {
        assertEquals(listOf("t2"), ProjectEditor.deleteTrack(start, "t1").tracks.map { it.id })
        assertTrue(runCatching { ProjectEditor.deleteTrack(ProjectEditor.deleteTrack(start, "t1"), "t2") }.isFailure)
        assertEquals("x".repeat(60), ProjectEditor.renameTrack(start, "t1", "x".repeat(99)).tracks[0].name)
        assertEquals("New", ProjectEditor.renameProject(start, "  New ").name)
        assertEquals(listOf("a"), ProjectEditor.pruneUnusedAssets(start).assets.map { it.id })
    }

    @Test
    fun storeDuplicatesWithAssetsAndSummarises() {
        val store = ProjectStore(tmp.root)
        store.save(start)
        store.assetWav("p", "a").writeText("audio")
        store.assetPeaks("p", "a").writeText("peaks")
        val copy = store.duplicate("p", "p2", "P (copy)", "2026-12-16T10:00:00Z")
        assertEquals("p2", copy.id)
        assertEquals(start.tracks, store.load("p2").tracks)
        assertEquals("audio", store.assetWav("p2", "a").readText())
        assertEquals("peaks", store.assetPeaks("p2", "a").readText())
        val summaries = store.list()
        assertEquals(listOf("p2", "p"), summaries.map { it.id }) // most recently updated first
        assertEquals(10L, summaries[1].lengthFrames)
        assertEquals(2, summaries[1].trackCount)
        assertEquals(1, summaries[1].clipCount)
        store.delete("p")
        assertEquals(listOf("p2"), store.list().map { it.id })
        assertTrue(store.assetWav("p2", "a").exists())
    }
}
