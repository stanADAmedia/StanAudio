package com.stanaudio.engine.export

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stanaudio.engine.importing.AudioImporter
import com.stanaudio.engine.playback.PlaybackClip
import com.stanaudio.engine.playback.TrackParams
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Export on a device, then decode the result with the platform decoders (as any player would). */
@RunWith(AndroidJUnit4::class)
class ExporterRoundTripTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File
    private lateinit var asset: File

    @Before
    fun setUp() {
        dir = File(context.cacheDir, "export-test").apply { deleteRecursively(); mkdirs() }
        val source = File(dir, "src.wav")
        InstrumentationRegistry.getInstrumentation().context.assets.open("fixtures/wav_s16_44k_stereo.wav").use { input ->
            source.outputStream().use { input.copyTo(it) }
        }
        asset = File(dir, "asset.wav")
        runBlocking { AudioImporter(context).import(Uri.fromFile(source), asset, File(dir, "asset.peaks")) }
    }

    private val tracks get() = listOf(listOf(PlaybackClip(asset.absolutePath, 0, 0, 44_100, 0f, 0, 0, 2, 2)))
    private val params = listOf(TrackParams(0f, 0f, mute = false, solo = false))

    private fun decode(file: File): Pair<Int, ShortArray> {
        val wav = File(dir, file.name + ".decoded.wav")
        val result = runBlocking { AudioImporter(context).import(Uri.fromFile(file), wav, File(dir, "x.peaks")) }
        val b = ByteBuffer.wrap(wav.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val samples = ShortArray((b.capacity() - 44) / 2)
        b.position(44)
        b.asShortBuffer().get(samples)
        return result.frames.toInt() to samples
    }

    private fun frequency(samples: ShortArray): Double {
        var first = -1; var last = -1; var n = 0
        for (i in 1 until samples.size / 2) {
            if (samples[2 * (i - 1)] < 0 && samples[2 * i] >= 0) { if (first < 0) first = i; last = i; n++ }
        }
        return (n - 1) * 44_100.0 / (last - first)
    }

    @Test
    fun mp3ExportDecodesBackToTheSameSound() {
        val out = File(dir, "out.mp3")
        val progress = mutableListOf<Float>()
        val r = runBlocking { Exporter.export(tracks, params, 0f, ExportOptions(title = "Тест"), out) { progress += it } }
        assertEquals(ExportResult.Status.OK, r.status)
        assertFalse(r.limited)
        assertEquals(44_100L, r.frames)
        assertEquals(1f, progress.last())
        val (frames, samples) = decode(out)
        assertTrue("decoded $frames frames", abs(frames - 44_100) <= 64) // gapless thanks to the Info tag
        assertEquals(440.0, frequency(samples), 2.0)
    }

    @Test
    fun wav48kMonoExport() {
        val out = File(dir, "out.wav")
        val r = runBlocking {
            Exporter.export(tracks, params, 0f, ExportOptions(format = ExportFormat.WAV, sampleRate = 48_000, channels = 1), out)
        }
        assertEquals(ExportResult.Status.OK, r.status)
        val bytes = out.readBytes()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, b.getShort(22).toInt())
        assertEquals(48_000, b.getInt(24))
        assertTrue(abs(r.frames - 48_000) <= 2)
        assertEquals(bytes.size - 44, b.getInt(40))
        val (frames, samples) = decode(out) // back to the 44.1 kHz project format
        assertTrue(abs(frames - 44_100) <= 4)
        assertEquals(440.0, frequency(samples), 2.0)
    }
}
