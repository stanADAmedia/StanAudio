package com.stanaudio.app.export

import com.stanaudio.core.model.ExportFormat
import com.stanaudio.core.model.ExportSettings
import com.stanaudio.core.model.Mp3Mode
import com.stanaudio.core.model.WavBitDepth
import com.stanaudio.engine.export.WavEncoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportSpecTest {

    @Test
    fun standardMp3() {
        val o = ExportSpec.options(ExportSettings(), "Песня")
        assertEquals(com.stanaudio.engine.export.ExportFormat.MP3, o.format)
        assertEquals(44_100, o.sampleRate)
        assertEquals(2, o.channels)
        assertFalse(o.mp3Vbr)
        assertEquals(320, o.mp3BitrateKbps)
        assertEquals("Песня", o.title)
        assertEquals("MP3 · 320 kbps · 44.1 kHz · stereo", ExportSpec.summary(ExportSettings(), "stereo", "mono"))
    }

    @Test
    fun fullSettings() {
        val s = ExportSettings(
            format = ExportFormat.WAV, sampleRate = 48_000, wavBitDepth = WavBitDepth.FLOAT_32, channels = 1, normalize = true,
        )
        val o = ExportSpec.options(s, "")
        assertEquals(com.stanaudio.engine.export.ExportFormat.WAV, o.format)
        assertEquals(WavEncoding.FLOAT_32, o.wavEncoding)
        assertEquals(48_000, o.sampleRate)
        assertEquals(1, o.channels)
        assertTrue(o.normalize)
        assertEquals("WAV · 32-bit float · 48 kHz · mono", ExportSpec.summary(s, "stereo", "mono"))
        val vbr = ExportSettings(mp3Mode = Mp3Mode.VBR, mp3VbrQuality = 2)
        assertTrue(ExportSpec.options(vbr, "").mp3Vbr)
        assertEquals("MP3 · VBR V2 · 44.1 kHz · stereo", ExportSpec.summary(vbr, "stereo", "mono"))
    }

    @Test
    fun fileNames() {
        assertEquals("My song.mp3", ExportSpec.fileName("My song", ExportSettings()))
        assertEquals("a_b_c.wav", ExportSpec.fileName("a/b:c", ExportSettings(format = ExportFormat.WAV)))
        assertEquals("Проект 1", ExportSpec.baseName("Проект 1"))
        assertEquals("StanAudio", ExportSpec.baseName(" ... "))
        assertEquals(80, ExportSpec.baseName("x".repeat(200)).length)
        assertEquals("audio/mpeg", ExportSpec.mimeType(ExportSettings()))
        assertEquals("audio/wav", ExportSpec.mimeType(ExportSettings(format = ExportFormat.WAV)))
    }
}
