package com.stanaudio.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectModelTest {

    private val asset = Asset("a1", "song.mp3", "hash", lengthFrames = 441_000, file = "assets/a1.wav")

    private fun project(vararg tracks: Track) = Project(
        id = "p1",
        name = "Test",
        createdAt = "2026-12-16T00:00:00Z",
        updatedAt = "2026-12-16T00:00:00Z",
        assets = listOf(asset),
        tracks = tracks.toList(),
    )

    private fun clip(id: String = "c1", offset: Long = 0, length: Long = 44_100) =
        Clip(id = id, assetId = "a1", startFrame = 0, sourceOffsetFrames = offset, lengthFrames = length)

    @Test
    fun jsonRoundTripPreservesEverything() {
        val original = project(
            Track(
                id = "t1", name = "Дорожка 1", gainDb = -3.0, pan = 0.5,
                clips = listOf(clip().copy(fadeIn = Fade(100, FadeCurve.LINEAR), zOrder = 2)),
            ),
        ).copy(exportSettings = ExportSettings(format = ExportFormat.WAV, wavBitDepth = WavBitDepth.PCM_24))

        val decoded = ProjectJson.decode(ProjectJson.encode(original))

        assertEquals(original, decoded)
    }

    @Test
    fun wavBitDepthUsesShortNamesInJson() {
        val text = ProjectJson.encode(project().copy(exportSettings = ExportSettings(wavBitDepth = WavBitDepth.FLOAT_32)))
        assertTrue(text.contains("\"wavBitDepth\": \"32f\""))
    }

    @Test
    fun unknownKeysAreIgnored() {
        val text = ProjectJson.encode(project()).replaceFirst("{", "{\n  \"futureField\": 42,")
        assertEquals("p1", ProjectJson.decode(text).id)
    }

    @Test
    fun fiveTracksAreValidSixAreNot() {
        val five = project(*Array(5) { Track("t$it", "T$it") })
        val six = project(*Array(6) { Track("t$it", "T$it") })
        assertTrue(ProjectValidator.isValid(five))
        assertFalse(ProjectValidator.isValid(six))
    }

    @Test
    fun clipMustStayInsideAsset() {
        val ok = project(Track("t1", "T", clips = listOf(clip(offset = 400_000, length = 41_000))))
        val bad = project(Track("t1", "T", clips = listOf(clip(offset = 400_000, length = 41_001))))
        assertTrue(ProjectValidator.isValid(ok))
        assertFalse(ProjectValidator.isValid(bad))
    }

    @Test
    fun fadesMustFitInsideClip() {
        val bad = clip(length = 100).copy(fadeIn = Fade(60), fadeOut = Fade(41))
        assertFalse(ProjectValidator.isValid(project(Track("t1", "T", clips = listOf(bad)))))
    }

    @Test
    fun overlappingClipsAreAllowed() {
        val a = clip("c1").copy(startFrame = 0)
        val b = clip("c2").copy(startFrame = 22_050)
        assertTrue(ProjectValidator.isValid(project(Track("t1", "T", clips = listOf(a, b)))))
    }

    @Test
    fun defaultExportSettingsAreTheStandardOnes() {
        val s = ExportSettings()
        assertEquals(44_100, s.sampleRate)
        assertEquals(WavBitDepth.PCM_16, s.wavBitDepth)
        assertEquals(Mp3Mode.CBR, s.mp3Mode)
        assertEquals(320, s.mp3Bitrate)
        assertEquals(2, s.channels)
    }
}
