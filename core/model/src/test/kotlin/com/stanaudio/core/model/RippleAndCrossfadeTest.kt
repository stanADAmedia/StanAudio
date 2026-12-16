package com.stanaudio.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RippleAndCrossfadeTest {

    private val asset = Asset("a", "a.wav", "h", lengthFrames = 1_000_000, file = "assets/a.wav")
    private fun clip(id: String, start: Long, length: Long) = Clip(id, "a", startFrame = start, lengthFrames = length)

    private val project = Project(
        id = "p", name = "P", createdAt = "", updatedAt = "", assets = listOf(asset),
        tracks = listOf(
            Track("t1", "T1", clips = listOf(clip("a1", 0, 1_000), clip("a2", 2_000, 1_000), clip("a3", 5_000, 1_000))),
            Track("t2", "T2", clips = listOf(clip("b1", 1_000, 500), clip("b2", 3_000, 500))),
        ),
    )

    private fun Project.start(id: String) = ProjectEditor.findClip(this, id)!!.clip.startFrame
    private fun Project.trackOf(id: String) = ProjectEditor.findClip(this, id)!!.track.id

    @Test
    fun linkedClipsPerMode() {
        assertEquals(emptySet<String>(), ProjectEditor.linkedClips(project, "a2", RippleMode.CLIP))
        assertEquals(setOf("a3"), ProjectEditor.linkedClips(project, "a2", RippleMode.TRACK))
        assertEquals(setOf("a3", "b2"), ProjectEditor.linkedClips(project, "a2", RippleMode.ALL))
    }

    @Test
    fun moveDragsTheLinkedClips() {
        val track = ProjectEditor.moveClip(project, "a2", "t1", 2_500, RippleMode.TRACK)
        assertEquals(listOf(2_500L, 5_500L, 3_000L), listOf(track.start("a2"), track.start("a3"), track.start("b2")))
        val all = ProjectEditor.moveClip(project, "a2", "t2", 2_500, RippleMode.ALL)
        assertEquals(listOf(2_500L, 5_500L, 3_500L), listOf(all.start("a2"), all.start("a3"), all.start("b2")))
        assertEquals("t2", all.trackOf("a2"))   // the dragged clip changes track…
        assertEquals("t1", all.trackOf("a3"))   // …the linked ones stay on theirs
        assertEquals(1_000L, all.start("b1"))   // earlier clips do not move
        // Moving left stops when the earliest moving clip reaches zero.
        val left = ProjectEditor.moveClip(project, "a2", "t1", -9_999, RippleMode.TRACK)
        assertEquals(listOf(0L, 3_000L), listOf(left.start("a2"), left.start("a3")))
    }

    @Test
    fun rippleDeleteClosesTheGap() {
        val track = ProjectEditor.deleteClip(project, "a2", RippleMode.TRACK)
        assertEquals(4_000L, track.start("a3"))
        assertEquals(3_000L, track.start("b2"))
        val all = ProjectEditor.deleteClip(project, "a2", RippleMode.ALL)
        assertEquals(listOf(4_000L, 2_000L), listOf(all.start("a3"), all.start("b2")))
        val plain = ProjectEditor.deleteClip(project, "a2")
        assertEquals(5_000L, plain.start("a3"))
    }

    @Test
    fun rippleDeleteRange() {
        // Delete 2 000…3 000 on t1 (removes a2 entirely), close the gap.
        val track = ProjectEditor.deleteRange(project, setOf("t1"), 2_000, 3_000, RippleMode.TRACK) { "n" }
        assertEquals(4_000L, track.start("a3"))
        assertEquals(3_000L, track.start("b2"))
        val all = ProjectEditor.deleteRange(project, setOf("t1"), 2_000, 3_000, RippleMode.ALL) { "n" }
        assertEquals(listOf(4_000L, 2_000L), listOf(all.start("a3"), all.start("b2")))
        assertTrue(ProjectValidator.isValid(all))
    }

    @Test
    fun crossfadesOnPartialOverlapsOnly() {
        val t = Track(
            "t", "T",
            clips = listOf(
                clip("x", 0, 1_000),      // 0…1000
                clip("y", 800, 1_000),    // 800…1800: overlaps x by 200
                clip("z", 1_500, 1_000),  // 1500…2500: overlaps y by 300
                clip("inner", 100, 200),  // inside x: no crossfade
                clip("far", 5_000, 100),
            ),
        )
        val x = Crossfades.of(t)
        assertEquals(Crossfades.Lengths(0, 200), x["x"])
        assertEquals(Crossfades.Lengths(200, 300), x["y"])
        assertEquals(Crossfades.Lengths(300, 0), x["z"])
        assertEquals(null, x["inner"])
        assertEquals(null, x["far"])
        assertEquals(emptyMap<String, Crossfades.Lengths>(), Crossfades.of(project.tracks[0]))
    }
}
