package com.stanaudio.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipEditTest {

    private val min = ProjectLimits.MIN_CLIP_FRAMES
    private val asset = Asset("a", "a.wav", "h", lengthFrames = 10_000, file = "assets/a.wav")
    private val base = Project(
        id = "p", name = "P", createdAt = "", updatedAt = "",
        assets = listOf(asset),
        tracks = listOf(
            Track("t1", "T1", clips = listOf(Clip("c1", "a", startFrame = 1_000, sourceOffsetFrames = 2_000, lengthFrames = 5_000))),
            Track("t2", "T2", clips = listOf(Clip("x", "a", startFrame = 0, lengthFrames = 100, zOrder = 3))),
        ),
    )

    private fun Project.clip(id: String) = ProjectEditor.findClip(this, id)!!.clip
    private fun Project.trackOf(id: String) = ProjectEditor.findClip(this, id)!!.track.id

    @Test
    fun moveWithinAndAcrossTracks() {
        var p = ProjectEditor.moveClip(base, "c1", "t1", 3_000)
        assertEquals(3_000L, p.clip("c1").startFrame)
        p = ProjectEditor.moveClip(p, "c1", "t2", -50)
        assertEquals("t2", p.trackOf("c1"))
        assertEquals(0L, p.clip("c1").startFrame)
        assertEquals(4, p.clip("c1").zOrder) // on top of the clip already there
        assertTrue(p.tracks[0].clips.isEmpty())
        assertTrue(ProjectValidator.isValid(p))
    }

    @Test
    fun trimStartKeepsAudioInPlaceAndStopsAtLimits() {
        var p = ProjectEditor.trimClipStart(base, "c1", 1_500)
        with(p.clip("c1")) {
            assertEquals(1_500L, startFrame)
            assertEquals(2_500L, sourceOffsetFrames) // audio did not move
            assertEquals(4_500L, lengthFrames)
            assertEquals(6_000L, endFrame)
        }
        // Extending left stops at timeline zero (here before the asset start would be reached).
        p = ProjectEditor.trimClipStart(base, "c1", 0)
        with(p.clip("c1")) {
            assertEquals(0L, startFrame)
            assertEquals(1_000L, sourceOffsetFrames)
            assertEquals(6_000L, lengthFrames)
        }
        assertTrue(ProjectValidator.isValid(p))
        // …or shorter than the minimum length.
        p = ProjectEditor.trimClipStart(base, "c1", 999_999)
        assertEquals(min, p.clip("c1").lengthFrames)
        assertEquals(6_000L, p.clip("c1").endFrame)
    }

    @Test
    fun trimStartCannotGoBeforeTimelineZero() {
        val p = ProjectEditor.trimClipStart(base.copy(tracks = listOf(base.tracks[0].copy(
            clips = listOf(Clip("c", "a", startFrame = 300, sourceOffsetFrames = 2_000, lengthFrames = 1_000)),
        ))), "c", -500)
        assertEquals(0L, p.clip("c").startFrame)
        assertEquals(1_700L, p.clip("c").sourceOffsetFrames)
    }

    @Test
    fun trimEndStopsAtAssetEndAndMinimum() {
        var p = ProjectEditor.trimClipEnd(base, "c1", 4_000)
        assertEquals(3_000L, p.clip("c1").lengthFrames)
        p = ProjectEditor.trimClipEnd(base, "c1", 999_999)
        assertEquals(8_000L, p.clip("c1").lengthFrames) // asset 10 000 − offset 2 000
        p = ProjectEditor.trimClipEnd(base, "c1", 0)
        assertEquals(min, p.clip("c1").lengthFrames)
    }

    @Test
    fun trimmingShortensFades() {
        var p = ProjectEditor.setFadeIn(base, "c1", 2_000)
        p = ProjectEditor.setFadeOut(p, "c1", 2_000)
        p = ProjectEditor.trimClipEnd(p, "c1", 1_000 + 3_000)
        with(p.clip("c1")) {
            assertEquals(3_000L, lengthFrames)
            assertEquals(2_000L, fadeOut.lengthFrames)
            assertEquals(1_000L, fadeIn.lengthFrames)
        }
        assertTrue(ProjectValidator.isValid(p))
    }

    @Test
    fun splitMakesTwoContiguousClips() {
        var p = ProjectEditor.setClipGain(base, "c1", -6.0)
        p = ProjectEditor.setFadeIn(p, "c1", 500, FadeCurve.LINEAR)
        p = ProjectEditor.setFadeOut(p, "c1", 700)
        p = ProjectEditor.splitClip(p, "c1", 3_000, "c2")
        val left = p.clip("c1")
        val right = p.clip("c2")
        assertEquals(1_000L, left.startFrame)
        assertEquals(2_000L, left.lengthFrames)
        assertEquals(3_000L, right.startFrame)
        assertEquals(4_000L, right.sourceOffsetFrames) // continues the audio exactly
        assertEquals(3_000L, right.lengthFrames)
        assertEquals(500L, left.fadeIn.lengthFrames)
        assertEquals(0L, left.fadeOut.lengthFrames)
        assertEquals(0L, right.fadeIn.lengthFrames)
        assertEquals(700L, right.fadeOut.lengthFrames)
        assertEquals(-6.0, right.gainDb, 0.0)
        assertTrue(ProjectValidator.isValid(p))
    }

    @Test
    fun splitTooCloseToAnEdgeIsRefused() {
        val c = base.clip("c1")
        assertFalse(ProjectEditor.canSplit(c, c.startFrame + min - 1))
        assertTrue(ProjectEditor.canSplit(c, c.startFrame + min))
        assertFalse(ProjectEditor.canSplit(c, c.endFrame))
        assertTrue(runCatching { ProjectEditor.splitClip(base, "c1", c.endFrame - 1, "n") }.isFailure)
    }

    @Test
    fun duplicateDeleteGainAndFades() {
        var p = ProjectEditor.duplicateClip(base, "c1", "d")
        assertEquals(6_000L, p.clip("d").startFrame)
        assertEquals(1, p.clip("d").zOrder)
        p = ProjectEditor.deleteClip(p, "c1")
        assertEquals(null, ProjectEditor.findClip(p, "c1"))
        assertEquals(12.0, ProjectEditor.setClipGain(p, "d", 40.0).clip("d").gainDb, 0.0)
        p = ProjectEditor.setFadeIn(p, "d", 4_000)
        p = ProjectEditor.setFadeOut(p, "d", 4_000) // only 1 000 left
        assertEquals(1_000L, p.clip("d").fadeOut.lengthFrames)
        p = ProjectEditor.setFadeOut(p, "d", 10, FadeCurve.LOGARITHMIC)
        assertEquals(FadeCurve.LOGARITHMIC, p.clip("d").fadeOut.curve)
        p = ProjectEditor.resetFades(p, "d")
        assertEquals(0L, p.clip("d").fadeIn.lengthFrames + p.clip("d").fadeOut.lengthFrames)
        assertEquals(FadeCurve.LOGARITHMIC, p.clip("d").fadeOut.curve)
    }
}

class DeleteRangeTest {
    private val asset = Asset("a", "a.wav", "h", lengthFrames = 100_000, file = "assets/a.wav")
    private fun clip(id: String, start: Long, length: Long, offset: Long = 0) =
        Clip(id, "a", startFrame = start, sourceOffsetFrames = offset, lengthFrames = length,
            fadeIn = Fade(100), fadeOut = Fade(200))

    private val project = Project(
        id = "p", name = "P", createdAt = "", updatedAt = "", assets = listOf(asset),
        tracks = listOf(
            Track("t1", "T1", clips = listOf(
                clip("inside", 12_000, 3_000),
                clip("left", 5_000, 7_000),    // 5 000…12 000: crosses the left edge (10 000)
                clip("right", 18_000, 6_000),  // 18 000…24 000: crosses the right edge (20 000)
                clip("outside", 30_000, 1_000),
            )),
            Track("t2", "T2", clips = listOf(clip("span", 0, 40_000, offset = 1_000))),
            Track("t3", "T3", clips = listOf(clip("untouched", 0, 40_000))),
        ),
    )

    private var ids = 0
    private fun cut(tracks: Set<String>, from: Long = 10_000, to: Long = 20_000) =
        ProjectEditor.deleteRange(project, tracks, from, to) { "new${++ids}" }

    @Test
    fun removesTrimsAndCuts() {
        val p = cut(setOf("t1", "t2"))
        val t1 = p.tracks[0].clips.associateBy { it.id }
        assertEquals(setOf("left", "right", "outside"), t1.keys)
        assertEquals(10_000L, t1["left"]!!.endFrame)
        assertEquals(0L, t1["left"]!!.fadeOut.lengthFrames)
        assertEquals(100L, t1["left"]!!.fadeIn.lengthFrames)
        with(t1["right"]!!) {
            assertEquals(20_000L, startFrame)
            assertEquals(2_000L, sourceOffsetFrames) // audio stays in place
            assertEquals(4_000L, lengthFrames)
            assertEquals(0L, fadeIn.lengthFrames)
            assertEquals(200L, fadeOut.lengthFrames)
        }
        val t2 = p.tracks[1].clips
        assertEquals(listOf("span", "new1"), t2.map { it.id })
        assertEquals(10_000L, t2[0].endFrame)
        assertEquals(20_000L, t2[1].startFrame)
        assertEquals(21_000L, t2[1].sourceOffsetFrames)
        assertEquals(40_000L, t2[1].endFrame)
        assertEquals(project.tracks[2], p.tracks[2]) // only the selected tracks change
        assertTrue(ProjectValidator.isValid(p))
    }

    @Test
    fun reversedRangeAndTinyLeftoversAndEmptyRange() {
        assertEquals(cut(setOf("t1")).tracks[0], cut(setOf("t1"), 20_000, 10_000).tracks[0])
        // Leaving 200 frames (< 10 ms) of "left" on the left: that piece disappears.
        val p = ProjectEditor.deleteRange(project, setOf("t1"), 5_200, 20_000) { "x" }
        assertTrue(p.tracks[0].clips.none { it.id == "left" })
        assertEquals(project, ProjectEditor.deleteRange(project, setOf("t1"), 7_000, 7_000) { "x" })
    }
}
