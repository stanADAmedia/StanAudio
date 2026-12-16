package com.stanaudio.engine.playback

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stanaudio.engine.importing.AudioImporter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Plays a real imported asset through Oboe on a device or emulator. */
@RunWith(AndroidJUnit4::class)
class PlaybackEngineTest {

    private lateinit var engine: PlaybackEngine
    private lateinit var asset: File

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "playback-test").apply { deleteRecursively(); mkdirs() }
        val source = File(dir, "src.wav")
        InstrumentationRegistry.getInstrumentation().context.assets.open("fixtures/wav_s16_44k_stereo.wav").use { input ->
            source.outputStream().use { input.copyTo(it) }
        }
        asset = File(dir, "asset.wav")
        runBlocking { AudioImporter(context).import(Uri.fromFile(source), asset, File(dir, "asset.peaks")) }
        engine = PlaybackEngine()
        // Two copies of the 1 s asset back to back on track 0: 2 s of audio.
        engine.setLayout(listOf(listOf(clip(0), clip(44_100))))
        engine.setTrackParams(0, TrackParams(gainDb = 0f, pan = 0f, mute = false, solo = false))
        engine.setMasterGain(0f)
    }

    @After
    fun tearDown() = engine.close()

    private fun clip(start: Long) = PlaybackClip(asset.absolutePath, start, 0, 44_100, 0f, 0, 0, 2, 2)

    @Test
    fun playsAdvancesMetersAndPauses() {
        assertTrue("audio output should open", engine.play())
        Thread.sleep(600)
        assertTrue(engine.isPlaying)
        val playing = engine.position
        assertTrue("position $playing should have advanced", playing in 8_000..44_100)
        val peaks = engine.takePeaks()
        assertTrue("track meter ${peaks[0]}", peaks[0] in 0.4f..0.6f) // 0.5-amplitude sine
        assertTrue("master meter ${peaks[PlaybackEngine.MASTER]}", peaks[PlaybackEngine.MASTER] > 0.4f)

        engine.pause()
        Thread.sleep(200)
        assertFalse(engine.isPlaying)
        val paused = engine.position
        Thread.sleep(200)
        assertEquals("position must not move while paused", paused, engine.position)
        assertTrue(paused >= playing)
    }

    @Test
    fun seekAndStopAtTheEnd() {
        engine.seek(80_000) // 0.1 s before the end
        assertEquals(80_000L, engine.position)
        assertTrue(engine.play())
        Thread.sleep(700)
        assertFalse("playback stops at the end of the project", engine.isPlaying)
        assertEquals(88_200L, engine.position)
        // Play again from the end: starts over from the beginning.
        assertTrue(engine.play())
        Thread.sleep(300)
        assertTrue(engine.position in 1..44_100)
        engine.releaseOutput()
        assertFalse(engine.isPlaying)
    }

    @Test
    fun mutedTrackIsSilent() {
        engine.setTrackParams(0, TrackParams(gainDb = 0f, pan = 0f, mute = true, solo = false))
        assertTrue(engine.play())
        Thread.sleep(300)
        engine.takePeaks()
        Thread.sleep(200)
        assertEquals(0f, engine.takePeaks()[PlaybackEngine.MASTER])
    }
}
