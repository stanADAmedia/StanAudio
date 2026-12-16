package com.stanaudio.app.editor

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.stanaudio.app.ui.EditorLayout
import com.stanaudio.app.ui.theme.StanAudioTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the editor in its three layouts (TRD 7.2) to PNGs in app/build/outputs/roborazzi. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private fun shoot(name: String, layout: EditorLayout, selected: String?, dark: Boolean = false, state: EditorUiState = EditorFixtures.state(selected)) {
        compose.setContent {
            StanAudioTheme(darkTheme = dark) { EditorScreen(state, layout, RecordingActions()) }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun compactPhonePortrait() = shoot("compact", EditorLayout.COMPACT, selected = null)

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun compactWithSelectedClip() = shoot("compact_clip", EditorLayout.COMPACT, selected = "c3")

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun compactWithRegion() = shoot(
        "compact_region", EditorLayout.COMPACT, null,
        state = EditorFixtures.state(region = com.stanaudio.app.timeline.TimeRegion(3 * 44_100L, 9 * 44_100L, setOf("t2", "t3")), playing = true),
    )

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun crossfadeAndRipple() {
        // Bass clip c3 moved to 9 s overlaps c2 (2…10 s) by 1 s → crossfade; c2 selected with "All →".
        val base = EditorFixtures.state("c2")
        val p = com.stanaudio.core.model.ProjectEditor.moveClip(base.project!!, "c3", "t2", 9 * EditorFixtures.SR)
        shoot(
            "compact_crossfade_ripple", EditorLayout.COMPACT, "c2",
            state = base.copy(project = p, rippleMode = com.stanaudio.core.model.RippleMode.ALL),
        )
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun compactDark() = shoot("compact_dark", EditorLayout.COMPACT, selected = "c3", dark = true)

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun exportDialogAndResult() {
        val actions = RecordingActions()
        val done = com.stanaudio.app.export.ExportState.Done(
            android.net.Uri.parse("content://media/1"), "Demo song.mp3", "Music/StanAudio", "audio/mpeg", limited = true,
        )
        compose.setContent {
            StanAudioTheme(darkTheme = false) { EditorScreen(EditorFixtures.state().copy(export = done), EditorLayout.COMPACT, actions) }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/compact_export_done.png")
        compose.onNodeWithText("Open").performClick()
        compose.onNodeWithText("Share").performClick()

        compose.onNode(androidx.compose.ui.test.hasText("Export") and androidx.compose.ui.test.hasClickAction()).performClick()
        compose.onNodeWithText("WAV").performClick()
        compose.onNodeWithText("More settings").performClick()
        compose.onNodeWithText("Mono").assertDoesNotExist() // labels are lower-case
        compose.onNodeWithText("mono").performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/compact_export_dialog.png")
        compose.onNode(
            androidx.compose.ui.test.hasText("Export") and androidx.compose.ui.test.hasClickAction() and
                androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog()),
        ).performClick()
        org.junit.Assert.assertEquals(
            listOf(
                "open Demo song.mp3",
                "share Demo song.mp3",
                "exportSettings ExportSettings(format=WAV, sampleRate=44100, wavBitDepth=PCM_16, mp3Mode=CBR, mp3Bitrate=320, mp3VbrQuality=0, channels=2, normalize=false)",
                "exportSettings ExportSettings(format=MP3, sampleRate=44100, wavBitDepth=PCM_16, mp3Mode=CBR, mp3Bitrate=320, mp3VbrQuality=0, channels=1, normalize=false)",
                "export MP3",
            ),
            actions.calls,
        )
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun mediumPhoneLandscape() = shoot("medium_clip", EditorLayout.MEDIUM, selected = "c4")

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun undoAndTrackSheet() {
        val actions = RecordingActions()
        compose.setContent {
            StanAudioTheme(darkTheme = false) { EditorScreen(EditorFixtures.state(), EditorLayout.COMPACT, actions) }
        }
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.onNodeWithText("Bass", useUnmergedTree = true).performClick() // tap the name: opens the track sheet
        compose.onNodeWithText("Delete track").performClick() // has clips: asks first
        compose.onNodeWithText("Delete track?").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/compact_delete_track.png")
        compose.onNodeWithText("Delete").performClick()
        org.junit.Assert.assertEquals(listOf("undo", "selectTrack t2", "deleteTrack t2"), actions.calls)
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun mediumRegionCopyPaste() {
        val actions = RecordingActions()
        val state = EditorFixtures.state(region = com.stanaudio.app.timeline.TimeRegion(3 * 44_100L, 9 * 44_100L, setOf("t2", "t3")))
            .copy(canPaste = true)
        compose.setContent {
            StanAudioTheme(darkTheme = false) { EditorScreen(state, EditorLayout.MEDIUM, actions) }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/medium_region.png")
        compose.onNodeWithText("Copy").performClick()
        compose.onNodeWithText("Cut").performClick()
        compose.onNodeWithText("Paste").performClick()
        org.junit.Assert.assertEquals(listOf("copy", "cut", "paste"), actions.calls)
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun expandedTablet() = shoot("expanded_clip", EditorLayout.EXPANDED, selected = "c2")
}
