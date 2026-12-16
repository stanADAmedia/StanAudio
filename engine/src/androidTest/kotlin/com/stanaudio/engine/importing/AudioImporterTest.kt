package com.stanaudio.engine.importing

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stanaudio.engine.peaks.Peaks
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Imports real files through MediaCodec / the WAV parser on a device or emulator. */
@RunWith(AndroidJUnit4::class)
class AudioImporterTest {

    private lateinit var context: Context
    private lateinit var dir: File
    private lateinit var importer: AudioImporter

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        dir = File(context.cacheDir, "import-test").apply { deleteRecursively(); mkdirs() }
        importer = AudioImporter(context)
    }

    private fun fixture(name: String): Uri {
        val file = File(dir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open("fixtures/$name").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        return Uri.fromFile(file)
    }

    private class Wav(val rate: Int, val channels: Int, val bits: Int, val samples: ShortArray, val raw: ByteArray) {
        val frames get() = samples.size / channels
    }

    private fun readWav(file: File): Wav {
        val bytes = file.readBytes()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals("WAVE", String(bytes, 8, 4))
        val channels = b.getShort(22).toInt()
        val rate = b.getInt(24)
        val bits = b.getShort(34).toInt()
        val dataSize = b.getInt(40)
        assertEquals(bytes.size - 44, dataSize)
        val samples = ShortArray(dataSize / 2)
        b.position(44)
        b.asShortBuffer().get(samples)
        return Wav(rate, channels, bits, samples, bytes.copyOfRange(44, bytes.size))
    }

    private fun Wav.frequency(channel: Int): Double {
        var first = -1
        var last = -1
        var crossings = 0
        for (i in 1 until frames) {
            if (samples[(i - 1) * channels + channel] < 0 && samples[i * channels + channel] >= 0) {
                if (first < 0) first = i
                last = i
                crossings++
            }
        }
        return (crossings - 1) * rate.toDouble() / (last - first)
    }

    private fun Wav.peak(): Int = samples.maxOf { abs(it.toInt()) }

    private fun importOk(name: String, seconds: Double, frameTolerance: Int, levelTolerance: Int): Pair<AudioImporter.Result, Wav> {
        val wavOut = File(dir, "$name.out.wav")
        val peaksOut = File(dir, "$name.out.peaks")
        val progress = mutableListOf<Float>()
        val result = kotlinx.coroutines.runBlocking { importer.import(fixture(name), wavOut, peaksOut) { progress += it } }
        val wav = readWav(wavOut)
        assertEquals(name, 44100, wav.rate)
        assertEquals(name, 2, wav.channels)
        assertEquals(name, 16, wav.bits)
        assertEquals(name, result.frames, wav.frames.toLong())
        val expected = (seconds * 44100).toInt()
        assertTrue("$name: ${wav.frames} frames, expected $expected ± $frameTolerance", abs(wav.frames - expected) <= frameTolerance)
        assertEquals("$name frequency", 440.0, wav.frequency(0), 2.0)
        assertEquals("$name right channel frequency", 440.0, wav.frequency(1), 2.0)
        assertTrue("$name peak ${wav.peak()}", abs(wav.peak() - 16384) <= levelTolerance)
        assertEquals(1f, progress.last())
        val peaks = Peaks.read(peaksOut)
        assertEquals(result.frames, peaks.totalFrames)
        return result to wav
    }

    @Test
    fun wav16StereoAt44kIsCopiedBitExactly() {
        val (result, wav) = importOk("wav_s16_44k_stereo.wav", 1.0, 0, 5)
        assertTrue(result.lossless)
        val source = File(dir, "wav_s16_44k_stereo.wav").readBytes()
        val sourceData = source.copyOfRange(source.size - wav.raw.size, source.size)
        assertArrayEquals(sourceData, wav.raw)
    }

    @Test
    fun otherWavFormatsAreConverted() {
        assertFalse(importOk("wav_s24_48k_mono.wav", 1.0, 2, 5).first.lossless)
        importOk("wav_f32_96k_stereo.wav", 0.5, 2, 5)
        importOk("wav_u8_8k_mono.wav", 1.0, 2, 300)
    }

    @Test
    fun mp3AndAacAreDecoded() {
        // Gapless: the encoder delay and padding must be removed exactly once (fixtures are exactly 1 s;
        // ffmpeg decodes them to 44100 / 22050 / 48000 samples). A few ms of slack for resampling.
        importOk("mp3_cbr128_44k_stereo.mp3", 1.0, 64, 1200)
        importOk("mp3_vbr_22k_mono.mp3", 1.0, 64, 1200)
        importOk("aac_lc_48k_stereo.m4a", 1.0, 64, 1200)
    }

    @Test
    fun garbageAndTextAreRejectedAndLeaveNoFiles() = runTest {
        for (name in listOf("garbage.mp3", "text.wav")) {
            val out = File(dir, "$name.out.wav")
            val peaks = File(dir, "$name.out.peaks")
            try {
                importer.import(fixture(name), out, peaks)
                fail("$name should not import")
            } catch (e: ImportException) {
                assertTrue("$name: ${e.error}", e.error == ImportError.UNSUPPORTED_FORMAT || e.error == ImportError.CORRUPT)
            }
            assertFalse(out.exists())
            assertFalse(peaks.exists())
        }
    }

    @Test
    fun filesLongerThanAnHourAreRejectedUpFront() = runTest {
        // Header-only WAV that claims 61 minutes of 44.1 kHz stereo audio.
        val dataSize = 61 * 60 * 44100 * 4
        val header = ByteBuffer.allocate(44 + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(2).putInt(44100).putInt(44100 * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(dataSize).putInt(0)
        val file = File(dir, "long.wav").apply { writeBytes(header.array()) }
        try {
            importer.import(Uri.fromFile(file), File(dir, "long.out.wav"), File(dir, "long.out.peaks"))
            fail("should be too long")
        } catch (e: ImportException) {
            assertEquals(ImportError.TOO_LONG, e.error)
        }
    }
}
