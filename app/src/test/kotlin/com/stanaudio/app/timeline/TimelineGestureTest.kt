package com.stanaudio.app.timeline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.click
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import com.stanaudio.app.editor.EditorFixtures
import com.stanaudio.app.editor.RecordingActions
import com.stanaudio.app.ui.theme.StanAudioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Finger gestures on the timeline (TRD 4.4). Density 1 (mdpi), so dp == px:
 * 400 px wide, ruler 28 px, 4 lanes of 60 px. The demo project is 20 s long, so the view shows
 * 30 s: 3 307.5 frames per pixel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w600dp-h800dp-mdpi")
class TimelineGestureTest {

    @get:Rule val compose = createComposeRule()

    private val actions = RecordingActions()
    private val controller = TimelineController()
    private val fpp = 30.0 * 44_100 / 400

    private fun laneY(lane: Int) = 28f + lane * 60f + 30f
    private fun x(seconds: Double) = (seconds * 44_100 / fpp).toFloat()

    private fun show(selectedClipId: String? = null) {
        compose.setContent {
            StanAudioTheme(darkTheme = true) {
                Box(Modifier.size(400.dp, 300.dp)) {
                    Timeline(
                        project = EditorFixtures.project,
                        peaks = EditorFixtures.allPeaks,
                        playhead = 6 * EditorFixtures.SR,
                        playing = false,
                        selectedTrackId = "t2",
                        selectedClipId = selectedClipId,
                        snapEnabled = true,
                        missingAssetIds = emptySet(),
                        laneHeight = 60.dp,
                        rulerHeight = 28.dp,
                        actions = actions,
                        description = "timeline",
                        modifier = Modifier.size(400.dp, 300.dp),
                        controller = controller,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private val node get() = compose.onNodeWithContentDescription("timeline")

    @Before
    fun clear() = actions.calls.clear()

    @Test
    fun viewportFitsTheProject() {
        show()
        assertEquals(fpp, controller.viewport!!.framesPerPx, 1e-6)
    }

    @Test
    fun tapOnEmptyLaneMovesThePlayhead() {
        show()
        node.performTouchInput { click(Offset(200f, laneY(3))) }
        assertEquals(listOf("selectTrack t4", "selectClip null", "seek 661500"), actions.calls)
    }

    @Test
    fun tapOnAClipSelectsIt() {
        show()
        node.performTouchInput { click(Offset(50f, laneY(0))) }
        assertEquals(listOf("selectTrack t1", "selectClip c1"), actions.calls)
    }

    @Test
    fun longPressThenDragMovesTheClipToAnotherTrackWithSnapping() {
        show()
        node.performTouchInput { down(Offset(100f, laneY(2))) }
        compose.mainClock.advanceTimeBy(700) // long press
        node.performTouchInput {
            moveTo(Offset(130f, laneY(2) + 20f))
            moveTo(Offset(160f, laneY(3)))
        }
        compose.waitForIdle()
        assertTrue("a preview is shown while dragging", controller.preview != null)
        node.performTouchInput { up() }
        compose.waitForIdle()
        // Grabbed 4 s clip c4 at x 100, moved 60 px (198 450 frames) right → start 374 850, end 904 050;
        // the end snaps to the end of the drums clip (20 s = 882 000) → start 352 800.
        assertEquals(listOf("selectClip c4", "move c4 t4 352800"), actions.calls)
        assertEquals(null, controller.preview)
    }

    @Test
    fun quickSwipeScrollsAndDoesNotMoveClips() {
        show()
        // Zoom in first so there is something to scroll.
        controller.zoom(0f, 4f)
        val before = controller.viewport!!.scrollFrames
        node.performTouchInput { swipeLeft(startX = 300f, endX = 100f, durationMillis = 150) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue(actions.calls.none { it.startsWith("move") || it.startsWith("selectClip") })
        assertTrue("scrolled right", controller.viewport!!.scrollFrames > before)
    }

    @Test
    fun draggingTheEndHandleTrimsTheSelectedClip() {
        show(selectedClipId = "c4")
        val end = x(16.0) // c4 ends at 16 s
        node.performTouchInput {
            down(Offset(end - 2f, laneY(2) + 10f))
            moveTo(Offset(200f, laneY(2) + 10f))
            moveTo(Offset(180f, laneY(2) + 10f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("trimEnd c4 595350"), actions.calls) // 180 px × 3 307.5
    }

    @Test
    fun draggingTheFadeInHandleSetsTheFade() {
        show(selectedClipId = "c4")
        val handle = x(4.5) // fade-in of 0.5 s on a clip starting at 4 s
        val y = 28f + 2 * 60f + 10f // top band of lane 2
        node.performTouchInput {
            down(Offset(handle, y))
            moveTo(Offset(handle + 20f, y))
            up()
        }
        compose.waitForIdle()
        val call = actions.calls.single()
        assertTrue(call, call.startsWith("fadeIn c4 "))
        val frames = call.substringAfterLast(' ').toLong()
        assertEquals(22_050 + 20 * fpp, frames.toDouble(), fpp) // 0.5 s + 20 px
    }

    @Test
    fun pinchZooms() {
        show()
        val before = controller.viewport!!.framesPerPx
        node.performTouchInput {
            // finger 0: 190 → 100, finger 1: 210 → 300 (spread 20 → 200 px)
            pinch(Offset(190f, 150f), Offset(100f, 150f), Offset(210f, 150f), Offset(300f, 150f), durationMillis = 300)
        }
        compose.waitForIdle()
        val after = controller.viewport!!.framesPerPx
        assertTrue("zoomed in: $before -> $after", after < before / 3)
        assertTrue(actions.calls.none { it.startsWith("move") })
    }
}
