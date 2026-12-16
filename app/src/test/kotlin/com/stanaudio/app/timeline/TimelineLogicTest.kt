package com.stanaudio.app.timeline

import com.stanaudio.core.model.Asset
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.Fade
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineLogicTest {

    @Test
    fun viewportMapsAndZoomsAroundFocus() {
        val v = TimelineViewport(scrollFrames = 1_000.0, framesPerPx = 100.0, widthPx = 1_000f)
        assertEquals(0f, v.xOf(1_000))
        assertEquals(6_000L, v.frameAt(50f))
        val z = v.zoomedAround(focusX = 200f, factor = 2f)
        assertEquals(50.0, z.framesPerPx, 1e-9)
        assertEquals(v.frameAt(200f), z.frameAt(200f)) // frame under the fingers stays put
        // Zoom limits: ~10 ms … ~10 min across the width.
        assertEquals(441.0, v.zoomedAround(0f, 1e9f).visibleFrames, 1e-6)
        assertEquals(10 * 60.0 * 44_100, v.zoomedAround(0f, 1e-9f).visibleFrames, 1e-3)
    }

    @Test
    fun scrollingIsClamped() {
        val v = TimelineViewport(0.0, 100.0, 1_000f) // 100 000 frames visible
        assertEquals(0.0, v.scrolledBy(-50f, 1_000_000).scrollFrames, 0.0)
        assertEquals(950_000.0, v.scrolledBy(1e9f, 1_000_000).scrollFrames, 0.0) // end + half a screen
        assertEquals(0.0, v.scrolledBy(500f, 10_000).scrollFrames, 0.0) // short project: no scrolling
    }

    @Test
    fun fittingShowsTheProject() {
        assertEquals(30.0 * 44_100, TimelineViewport.fitting(0, 1_000f).visibleFrames, 1e-6)
        assertEquals(44_100.0 * 100 * 1.1, TimelineViewport.fitting(44_100L * 100, 1_000f).visibleFrames, 1e-3)
    }

    @Test
    fun gridStepFollowsZoomAndLabels() {
        assertEquals(4_410L, TimelineScale.stepFrames(framesPerPx = 50.0, minSpacingPx = 48f))   // 0.1 s
        assertEquals(44_100L, TimelineScale.stepFrames(framesPerPx = 500.0, minSpacingPx = 48f)) // 1 s
        assertEquals("1:05", TimelineScale.label(44_100L * 65, 44_100))
        assertEquals("0:01.5", TimelineScale.label(44_100L * 3 / 2, 4_410))
        assertEquals("0:00.25", TimelineScale.label(44_100L / 4, 441))
    }

    @Test
    fun snapPrefersObjectsThenGrid() {
        val targets = longArrayOf(0, 10_000, 20_000)
        // Clip spanning 9 950…14 950: its start is 50 frames from 10 000.
        assertEquals(Snapper.Result(50, 10_000), Snapper.snap(longArrayOf(9_950, 14_950), targets, 4_410, 100))
        // End edge closer than start edge.
        assertEquals(Snapper.Result(-20, 20_000), Snapper.snap(longArrayOf(14_000, 20_020), targets, null, 100))
        // Nothing near an object: grid (multiples of 4 410) within threshold.
        assertEquals(Snapper.Result(-30, 13_230), Snapper.snap(longArrayOf(13_260), targets, 4_410, 100))
        // Nothing in range at all.
        assertEquals(Snapper.Result(0, null), Snapper.snap(longArrayOf(15_000), targets, null, 100))
    }

    private val project = Project(
        id = "p", name = "P", createdAt = "", updatedAt = "",
        assets = listOf(Asset("a", "a", "h", 1_000_000, "a.wav")),
        tracks = listOf(
            Track(
                "t1", "T1",
                clips = listOf(
                    Clip("under", "a", startFrame = 0, lengthFrames = 50_000, zOrder = 0,
                        fadeIn = Fade(10_000), fadeOut = Fade(5_000)),
                    Clip("over", "a", startFrame = 30_000, lengthFrames = 40_000, zOrder = 1),
                ),
            ),
            Track("t2", "T2"),
        ),
    )
    private val viewport = TimelineViewport(0.0, 100.0, 1_000f) // 1 px = 100 frames
    private val lanes = LaneLayout(rulerHeight = 20f, laneHeight = 100f, laneCount = 2)

    private fun hit(x: Float, y: Float, selected: String? = null) =
        TimelineHitTest.hit(project, viewport, lanes, x, y, selected, handlePx = 10f)

    @Test
    fun scrolledLanesMapUnderTheFixedRuler() {
        val scrolled = LaneLayout(rulerHeight = 20f, laneHeight = 100f, laneCount = 5, scrollY = 150f)
        assertEquals(-130f, scrolled.top(0))
        assertEquals(null, scrolled.laneAt(10f)) // the ruler stays on top
        assertEquals(1, scrolled.laneAt(25f)) // 25 - 20 + 150 = 155 -> lane 1
        assertEquals(4, scrolled.nearestLane(900f))
    }

    @Test
    fun snapTargetsExcludeTheDraggedClip() {
        assertEquals(listOf(0L, 7L, 30_000L, 70_000L), Snapper.targets(project, "under", cursor = 7).toList())
    }

    @Test
    fun hitTestFindsRulerLanesAndTopmostClip() {
        assertTrue(hit(100f, 5f).inRuler)
        assertEquals(1, hit(100f, 150f).lane)
        assertNull(hit(100f, 150f).clip)
        assertEquals("under", hit(100f, 80f).clip?.id)
        assertEquals("over", hit(400f, 80f).clip?.id) // overlap: higher zOrder wins
        assertNull(hit(900f, 80f).clip)
    }

    @Test
    fun handlesOnlyOnTheSelectedClip() {
        assertEquals(ClipPart.BODY, hit(2f, 80f).part) // not selected: just the body
        assertEquals(ClipPart.TRIM_START, hit(2f, 80f, "under").part)
        assertEquals(ClipPart.FADE_IN, hit(98f, 30f, "under").part)   // fade-in handle at 10 000 → x 100
        assertEquals(ClipPart.FADE_OUT, hit(452f, 30f, "under").part) // fade-out handle at 45 000 → x 450
        // The selected clip's handle wins even where another clip lies on top.
        assertEquals(ClipPart.TRIM_END, hit(498f, 80f, "under").part)
        assertEquals("under", hit(498f, 80f, "under").clip?.id)
    }
}
