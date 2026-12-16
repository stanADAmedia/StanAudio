package com.stanaudio.app.editor

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.stanaudio.app.ui.EditorLayout
import com.stanaudio.app.ui.theme.StanAudioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** TalkBack: the timeline offers its gestures as custom actions (TRD 7.3). */
@RunWith(RobolectricTestRunner::class)
class AccessibilityTest {

    @get:Rule val compose = createComposeRule()

    private fun actionsOf(selected: String?): Pair<RecordingActions, List<androidx.compose.ui.semantics.CustomAccessibilityAction>> {
        val recorder = RecordingActions()
        compose.setContent {
            StanAudioTheme(darkTheme = false) { EditorScreen(EditorFixtures.state(selected), EditorLayout.COMPACT, recorder) }
        }
        val node = compose.onNodeWithContentDescription("Timeline", substring = true).fetchSemanticsNode()
        return recorder to node.config.getOrNull(SemanticsActions.CustomActions).orEmpty()
    }

    @Test
    fun clipsCanBeSelectedWithoutGestures() {
        val (recorder, actions) = actionsOf(null)
        val labels = actions.map { it.label }
        assertTrue(labels.toString(), labels.contains("Select vocals_take3.m4a on Vocals at 0:04.0"))
        assertTrue(labels.contains("Playhead 1 second forward"))
        actions.first { it.label.startsWith("Select drums.wav") }.action().also { ok -> assertTrue(ok) }
        assertEquals(listOf("selectClip c1"), recorder.calls)
    }

    @Test
    fun selectedClipCanBeNudgedAndMovedBetweenTracks() {
        val (recorder, actions) = actionsOf("c4") // vocals on track 3, starts at 4 s
        actions.first { it.label == "Move clip 1 second later" }.action().also { ok -> assertTrue(ok) }
        actions.first { it.label == "Move clip to Bass" }.action().also { ok -> assertTrue(ok) }
        actions.first { it.label == "Move clip to Guitar" }.action().also { ok -> assertTrue(ok) }
        assertEquals(listOf("move c4 t3 220500", "move c4 t2 176400", "move c4 t4 176400"), recorder.calls)
    }
}
