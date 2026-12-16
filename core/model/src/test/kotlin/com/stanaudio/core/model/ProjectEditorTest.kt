package com.stanaudio.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectEditorTest {

    @get:Rule val tmp = TemporaryFolder()

    private val empty = Project(
        id = "p1", name = "P", createdAt = "2026-12-16T00:00:00Z", updatedAt = "2026-12-16T00:00:00Z",
        tracks = listOf(Track("t1", "Track 1")),
    )
    private val asset = Asset("a1", "song.mp3", "h1", lengthFrames = 1000, file = "assets/a1.wav")

    @Test
    fun addTrackStopsAtFive() {
        var p = empty
        for (i in 2..5) p = ProjectEditor.addTrack(p, "t$i", "Track $i")
        assertEquals(5, p.tracks.size)
        assertFalse(ProjectEditor.canAddTrack(p))
        assertTrue(runCatching { ProjectEditor.addTrack(p, "t6", "Track 6") }.isFailure)
    }

    @Test
    fun addClipUsesWholeAssetAndStacksOnTop() {
        var p = ProjectEditor.addAsset(empty, asset)
        p = ProjectEditor.addClip(p, "t1", "c1", "a1", startFrame = 500)
        p = ProjectEditor.addClip(p, "t1", "c2", "a1", startFrame = 700)
        val clips = p.tracks[0].clips
        assertEquals(listOf(500L, 700L), clips.map { it.startFrame })
        assertEquals(listOf(1000L, 1000L), clips.map { it.lengthFrames })
        assertEquals(listOf(0, 1), clips.map { it.zOrder })
        assertEquals(1700L, ProjectEditor.lengthFrames(p))
        assertTrue(ProjectValidator.isValid(p))
    }

    @Test
    fun negativeStartIsClampedToZero() {
        val p = ProjectEditor.addClip(ProjectEditor.addAsset(empty, asset), "t1", "c1", "a1", startFrame = -10)
        assertEquals(0L, p.tracks[0].clips[0].startFrame)
    }

    @Test
    fun findsAssetByHashAndUnusedAssets() {
        val p = ProjectEditor.addAsset(empty, asset)
        assertEquals(asset, ProjectEditor.findAssetByHash(p, "h1"))
        assertNull(ProjectEditor.findAssetByHash(p, "other"))
        assertEquals(setOf("a1"), ProjectEditor.unusedAssetIds(p))
        assertEquals(emptySet<String>(), ProjectEditor.unusedAssetIds(ProjectEditor.addClip(p, "t1", "c", "a1", 0)))
    }

    @Test
    fun storeSavesLoadsListsAndCollectsGarbage() {
        val store = ProjectStore(tmp.root)
        val p = ProjectEditor.addAsset(empty, asset)
        store.save(p)
        assertEquals(p, store.load("p1"))
        assertEquals(listOf("p1"), store.list().map { it.id })
        assertEquals(p, store.mostRecent())

        store.assetWav("p1", "a1").writeText("x")
        store.assetWav("p1", "orphan").writeText("x")
        store.assetPeaks("p1", "orphan").writeText("x")
        store.collectGarbage(p)
        assertTrue(store.assetWav("p1", "a1").exists())
        assertFalse(store.assetWav("p1", "orphan").exists())
        assertFalse(store.assetPeaks("p1", "orphan").exists())

        // Saving again replaces the file and leaves no temp file behind.
        store.save(p.copy(name = "Renamed"))
        assertEquals("Renamed", store.load("p1").name)
        assertEquals(setOf("project.json", "assets"), store.projectDir("p1").list()!!.toSet())
    }
}
