package com.stanaudio.app.editor

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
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

    private fun shoot(name: String, layout: EditorLayout, selected: String?) {
        compose.setContent {
            StanAudioTheme(darkTheme = true) { EditorScreen(EditorFixtures.state(selected), layout, RecordingActions()) }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun compactPhonePortrait() = shoot("compact", EditorLayout.COMPACT, selected = null)

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun compactWithSelectedClip() = shoot("compact_clip", EditorLayout.COMPACT, selected = "c3")

    @Test @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun mediumPhoneLandscape() = shoot("medium_clip", EditorLayout.MEDIUM, selected = "c4")

    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun expandedTablet() = shoot("expanded_clip", EditorLayout.EXPANDED, selected = "c2")
}
