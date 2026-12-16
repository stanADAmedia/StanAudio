package com.stanaudio.app.playback

import com.stanaudio.core.model.Asset
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.Fade
import com.stanaudio.core.model.FadeCurve
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectStore
import com.stanaudio.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlaybackMapperTest {

    private val store = ProjectStore(File("/data/projects"))
    private val project = Project(
        id = "p", name = "P", createdAt = "", updatedAt = "",
        assets = listOf(Asset("a", "a.mp3", "h", 1000, "assets/a.wav")),
        tracks = listOf(
            Track(
                "t1", "T1", gainDb = -3.0, pan = 0.5, mute = true,
                clips = listOf(
                    Clip("c2", "a", startFrame = 500, lengthFrames = 100, zOrder = 1, gainDb = 2.0,
                        fadeIn = Fade(10, FadeCurve.LINEAR), fadeOut = Fade(20, FadeCurve.LOGARITHMIC)),
                    Clip("c1", "a", startFrame = 0, sourceOffsetFrames = 5, lengthFrames = 50, zOrder = 0),
                    Clip("gone", "missing-asset", startFrame = 0, lengthFrames = 50),
                ),
            ),
            Track("t2", "T2", solo = true),
        ),
    )

    @Test
    fun mapsClipsInZOrderAndSkipsMissingAssets() {
        val layout = PlaybackMapper.layout(project, store)
        assertEquals(2, layout.size)
        assertEquals(listOf(0L, 500L), layout[0].map { it.startFrame })
        val c2 = layout[0][1]
        assertEquals(File("/data/projects/p/assets/a.wav").absolutePath, c2.assetPath)
        assertEquals(2f, c2.gainDb)
        assertEquals(10L, c2.fadeInFrames)
        assertEquals(0, c2.fadeInCurve) // LINEAR
        assertEquals(1, c2.fadeOutCurve) // LOGARITHMIC
        assertEquals(5L, layout[0][0].sourceOffsetFrames)
        assertTrue(layout[1].isEmpty())
    }

    @Test
    fun overlappingClipsGetCrossfades() {
        val p = project.copy(
            tracks = listOf(
                Track("t", "T", clips = listOf(
                    Clip("a", "a", startFrame = 0, lengthFrames = 100),
                    Clip("b", "a", startFrame = 70, lengthFrames = 100, zOrder = 1),
                )),
            ),
        )
        val (a, b) = PlaybackMapper.layout(p, store)[0]
        assertEquals(30L, a.crossfadeOutFrames)
        assertEquals(0L, a.crossfadeInFrames)
        assertEquals(30L, b.crossfadeInFrames)
    }

    @Test
    fun mapsTrackParams() {
        val params = PlaybackMapper.trackParams(project)
        assertEquals(-3f, params[0].gainDb)
        assertEquals(0.5f, params[0].pan)
        assertTrue(params[0].mute)
        assertTrue(params[1].solo)
    }

    @Test
    fun meterScale() {
        assertEquals(1f, MeterBallistics.toScale(1f), 1e-6f)
        assertEquals(0.5f, MeterBallistics.toScale(0.001f * 1000f / 31.6227766f), 1e-4f) // −30 dB
        assertEquals(0f, MeterBallistics.toScale(0f))
        assertTrue(MeterBallistics.toScale(1.5f) > 1f)
        val b = MeterBallistics(1)
        assertEquals(1f, b.update(floatArrayOf(1f), 16)[0])
        assertEquals(1f - 20f / 60f, b.update(floatArrayOf(0f), 1000)[0], 1e-4f) // falls 20 dB per second
    }
}
