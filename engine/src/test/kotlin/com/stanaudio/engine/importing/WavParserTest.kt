package com.stanaudio.engine.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavParserTest {

    private fun chunk(id: String, body: ByteArray): ByteArray {
        val b = ByteBuffer.allocate(8 + body.size + body.size % 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put(id.toByteArray(Charsets.US_ASCII)).putInt(body.size).put(body)
        return b.array()
    }

    private fun fmt(tag: Int, channels: Int, rate: Int, bits: Int, extensibleSubTag: Int? = null): ByteArray {
        val size = if (extensibleSubTag != null) 40 else 16
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        val align = channels * bits / 8
        b.putShort(tag.toShort()).putShort(channels.toShort()).putInt(rate).putInt(rate * align)
            .putShort(align.toShort()).putShort(bits.toShort())
        if (extensibleSubTag != null) {
            b.putShort(22).putShort(bits.toShort()).putInt(3).putShort(extensibleSubTag.toShort())
        }
        return b.array()
    }

    private fun wav(vararg chunks: ByteArray, riffSizeOverride: Int? = null): ByteArray {
        val body = ByteArrayOutputStream().apply { chunks.forEach { write(it) } }.toByteArray()
        val head = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(riffSizeOverride ?: (4 + body.size)).put("WAVE".toByteArray())
        return head.array() + body
    }

    private fun parse(bytes: ByteArray): Pair<WavInfo, Int> {
        val input = ByteArrayInputStream(bytes)
        val info = WavParser.parse(input)
        return info to input.read() // first data byte
    }

    @Test
    fun parsesPlainPcm16AndStopsAtData() {
        val data = byteArrayOf(42, 0, 1, 0)
        val (info, first) = parse(wav(chunk("fmt ", fmt(1, 2, 44100, 16)), chunk("data", data)))
        assertEquals(WavInfo(44100, 2, PcmEncoding.S16, 4), info)
        assertEquals(42, first)
        assertEquals(4, info.blockAlign)
    }

    @Test
    fun skipsUnknownAndOddSizedChunks() {
        val (info, first) = parse(
            wav(
                chunk("LIST", ByteArray(3) { 9 }), // odd size: padded with one byte
                chunk("fmt ", fmt(1, 1, 22050, 8)),
                chunk("fact", ByteArray(4)),
                chunk("data", byteArrayOf(7)),
            ),
        )
        assertEquals(PcmEncoding.U8, info.encoding)
        assertEquals(22050, info.sampleRate)
        assertEquals(7, first)
    }

    @Test
    fun mapsAllSupportedEncodings() {
        assertEquals(PcmEncoding.S24, parse(wav(chunk("fmt ", fmt(1, 2, 48000, 24)), chunk("data", ByteArray(6)))).first.encoding)
        assertEquals(PcmEncoding.S32, parse(wav(chunk("fmt ", fmt(1, 1, 48000, 32)), chunk("data", ByteArray(4)))).first.encoding)
        assertEquals(PcmEncoding.F32, parse(wav(chunk("fmt ", fmt(3, 2, 96000, 32)), chunk("data", ByteArray(8)))).first.encoding)
        assertEquals(PcmEncoding.F64, parse(wav(chunk("fmt ", fmt(3, 1, 44100, 64)), chunk("data", ByteArray(8)))).first.encoding)
    }

    @Test
    fun understandsWaveFormatExtensible() {
        val (info, _) = parse(wav(chunk("fmt ", fmt(0xFFFE, 2, 48000, 24, extensibleSubTag = 1)), chunk("data", ByteArray(6))))
        assertEquals(PcmEncoding.S24, info.encoding)
        val (f, _) = parse(wav(chunk("fmt ", fmt(0xFFFE, 2, 48000, 32, extensibleSubTag = 3)), chunk("data", ByteArray(8))))
        assertEquals(PcmEncoding.F32, f.encoding)
    }

    @Test
    fun durationAndUnknownSize() {
        val (info, _) = parse(wav(chunk("fmt ", fmt(1, 2, 44100, 16)), chunk("data", ByteArray(44100 * 4))))
        assertEquals(1_000_000L, info.durationUs)
        // Streamed file: data size 0 means "unknown".
        val (streamed, _) = parse(wav(chunk("fmt ", fmt(1, 2, 44100, 16)), chunk("data", ByteArray(0))))
        assertEquals(-1L, streamed.dataSize)
        assertEquals(-1L, streamed.durationUs)
    }

    @Test
    fun rejectsUnsupportedAndCorruptFiles() {
        expect(ImportError.UNSUPPORTED_FORMAT) { parse(wav(chunk("fmt ", fmt(2, 2, 44100, 4)), chunk("data", ByteArray(4)))) } // ADPCM
        expect(ImportError.UNSUPPORTED_FORMAT) { parse("RIFF\u0000\u0000\u0000\u0000AVI LIST".toByteArray()) }
        expect(ImportError.CORRUPT) { parse(wav(chunk("data", ByteArray(4)))) } // no fmt
        expect(ImportError.CORRUPT) { parse(wav(chunk("fmt ", fmt(1, 2, 44100, 16)))) } // no data
        expect(ImportError.CORRUPT) { parse(wav(chunk("fmt ", fmt(1, 0, 44100, 16)), chunk("data", ByteArray(4)))) }
    }

    @Test
    fun sniffsWavHeader() {
        assertTrue(WavParser.isWav(wav(chunk("fmt ", fmt(1, 2, 44100, 16))).copyOf(12)))
        assertFalse(WavParser.isWav("ID3\u0004\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray()))
        assertFalse(WavParser.isWav(ByteArray(4)))
    }

    private fun expect(error: ImportError, block: () -> Unit) {
        try {
            block()
            fail("expected $error")
        } catch (e: ImportException) {
            assertEquals(error, e.error)
        }
    }
}
