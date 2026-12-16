package com.stanaudio.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FragmentsTest {

    private val asset = Asset("a", "a.wav", "h", lengthFrames = 1_000_000, file = "assets/a.wav")
    private fun clip(id: String, start: Long, length: Long, offset: Long = 0) =
        Clip(id, "a", startFrame = start, sourceOffsetFrames = offset, lengthFrames = length, fadeIn = Fade(100), fadeOut = Fade(100))

    private val project = Project(
        id = "p", name = "P", createdAt = "", updatedAt = "", assets = listOf(asset),
        tracks = listOf(
            Track("t1", "T1", clips = listOf(clip("a1", 0, 10_000))),
            Track("t2", "T2", clips = listOf(clip("b1", 4_000, 2_000))),
            Track("t3", "T3", clips = listOf(clip("c1", 3_000, 9_000, offset = 500))),
            Track("t4", "T4"),
        ),
    )
    private var n = 0
    private val ids = { "n${++n}" }

    @Test
    fun copyRegionCutsClipsToTheAreaAndKeepsTrackDistance() {
        val f = Fragments.copyRegion(project, setOf("t1", "t3"), 2_000, 6_000)
        assertEquals(4_000L, f.lengthFrames)
        assertEquals(3, f.tracks.size)              // t1, (t2 not selected: empty row), t3
        assertTrue(f.tracks[1].isEmpty())
        with(f.tracks[0].single()) {                // a1 cut to 2 000…6 000
            assertEquals(0L, startFrame)
            assertEquals(2_000L, sourceOffsetFrames)
            assertEquals(4_000L, lengthFrames)
            assertEquals(0L, fadeIn.lengthFrames)   // its edges were cut
            assertEquals(0L, fadeOut.lengthFrames)
        }
        with(f.tracks[2].single()) {                // c1 starts inside: 3 000…6 000
            assertEquals(1_000L, startFrame)
            assertEquals(500L, sourceOffsetFrames)
            assertEquals(3_000L, lengthFrames)
            assertEquals(100L, fadeIn.lengthFrames) // its own start is kept, with its fade
        }
        assertEquals(listOf(asset), f.assets)
    }

    @Test
    fun pasteOverlayAndInsert() {
        val f = Fragments.copyRegion(project, setOf("t1"), 0, 1_000)
        // Overlay at 20 000 on track 2.
        val overlay = Fragments.paste(project, f, 1, 20_000, RippleMode.CLIP, ids)
        assertEquals(listOf(4_000L, 20_000L), overlay.tracks[1].clips.map { it.startFrame })
        assertEquals(project.tracks[0], overlay.tracks[0])
        // Insert at 3 500 on track 2 with "Track →": b1 (4 000) moves right by 1 000; other tracks stay.
        val track = Fragments.paste(project, f, 1, 3_500, RippleMode.TRACK, ids)
        assertEquals(setOf(5_000L, 3_500L), track.tracks[1].clips.map { it.startFrame }.toSet())
        assertEquals(3_000L, track.tracks[2].clips.single().startFrame)
        // With "All →" every later clip on every track moves.
        val all = Fragments.paste(project, f, 1, 3_500, RippleMode.ALL, ids)
        assertEquals(3_000L, all.tracks[2].clips.single().startFrame) // starts before 3 500: stays
        assertEquals(0L, all.tracks[0].clips.single().startFrame)
        val later = Fragments.paste(project, f, 1, 2_500, RippleMode.ALL, ids)
        assertEquals(4_000L, later.tracks[2].clips.single().startFrame) // starts after 2 500: moves on another track too
        assertTrue(ProjectValidator.isValid(all))
    }

    @Test
    fun rowsBelowTheLastTrackFoldOntoIt() {
        val f = Fragments.copyRegion(project, setOf("t1", "t2", "t3"), 3_000, 6_000)
        val p = Fragments.paste(project, f, 3, 50_000, RippleMode.CLIP, ids)
        assertEquals(3, p.tracks[3].clips.size)
    }

    @Test
    fun copyClipAndPasteIntoAnotherProjectBringsTheAsset() {
        val f = Fragments.copyClip(project, "b1")!!
        assertEquals(2_000L, f.lengthFrames)
        val other = Project(id = "q", name = "Q", createdAt = "", updatedAt = "", tracks = listOf(Track("x", "X")))
        val p = Fragments.paste(other, f, 0, 100, RippleMode.CLIP, ids)
        assertEquals(listOf(asset), p.assets)
        assertEquals(100L, p.tracks[0].clips.single().startFrame)
        assertTrue(ProjectValidator.isValid(p))
    }
}
