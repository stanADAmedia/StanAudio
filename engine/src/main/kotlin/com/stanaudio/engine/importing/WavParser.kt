package com.stanaudio.engine.importing

import java.io.EOFException
import java.io.InputStream

/** Format of a WAV file's audio data, as read from its header. */
data class WavInfo(
    val sampleRate: Int,
    val channels: Int,
    val encoding: PcmEncoding,
    /** Size of the data chunk in bytes, or -1 if the header does not say (streamed files). */
    val dataSize: Long,
) {
    val blockAlign: Int get() = channels * encoding.bytesPerSample

    /** Duration in microseconds, or -1 if unknown. */
    val durationUs: Long
        get() = if (dataSize < 0) -1 else dataSize / blockAlign * 1_000_000 / sampleRate
}

/**
 * Minimal RIFF/WAVE header parser for PCM 8/16/24/32-bit and IEEE float 32/64-bit,
 * including WAVE_FORMAT_EXTENSIBLE. After [parse] the stream is positioned at the start of the audio data.
 */
object WavParser {
    private const val FORMAT_PCM = 1
    private const val FORMAT_FLOAT = 3
    private const val FORMAT_EXTENSIBLE = 0xFFFE

    /** True if [header] (at least 12 bytes) starts like a RIFF/WAVE file. */
    fun isWav(header: ByteArray): Boolean =
        header.size >= 12 && header.ascii(0) == "RIFF" && header.ascii(8) == "WAVE"

    fun parse(input: InputStream): WavInfo {
        try {
            val riff = input.readBytesExactly(12)
            if (!isWav(riff)) throw ImportException(ImportError.UNSUPPORTED_FORMAT, "not a RIFF/WAVE file")
            var format: Triple<Int, Int, PcmEncoding>? = null
            while (true) {
                val chunk = input.readBytesExactly(8)
                val id = chunk.ascii(0)
                val size = chunk.u32(4)
                when (id) {
                    "fmt " -> {
                        if (size < 16) throw ImportException(ImportError.CORRUPT, "fmt chunk too small")
                        val fmt = input.readBytesExactly(size.toInt())
                        if (size % 2 == 1L) input.skipExactly(1)
                        format = parseFormat(fmt)
                    }
                    "data" -> {
                        val (rate, channels, encoding) =
                            format ?: throw ImportException(ImportError.CORRUPT, "data before fmt")
                        val dataSize = if (size == 0L || size == 0xFFFFFFFFL) -1 else size
                        return WavInfo(rate, channels, encoding, dataSize)
                    }
                    else -> input.skipExactly(size + size % 2)
                }
            }
        } catch (e: EOFException) {
            throw ImportException(ImportError.CORRUPT, "truncated WAV header", e)
        }
    }

    private fun parseFormat(fmt: ByteArray): Triple<Int, Int, PcmEncoding> {
        var tag = fmt.u16(0)
        val channels = fmt.u16(2)
        val rate = fmt.u32(4)
        val blockAlign = fmt.u16(12)
        val bits = fmt.u16(14)
        if (tag == FORMAT_EXTENSIBLE) {
            if (fmt.size < 40) throw ImportException(ImportError.CORRUPT, "short WAVE_FORMAT_EXTENSIBLE")
            tag = fmt.u16(24) // first two bytes of the SubFormat GUID
        }
        val encoding = when {
            tag == FORMAT_PCM && bits == 8 -> PcmEncoding.U8
            tag == FORMAT_PCM && bits == 16 -> PcmEncoding.S16
            tag == FORMAT_PCM && bits == 24 -> PcmEncoding.S24
            tag == FORMAT_PCM && bits == 32 -> PcmEncoding.S32
            tag == FORMAT_FLOAT && bits == 32 -> PcmEncoding.F32
            tag == FORMAT_FLOAT && bits == 64 -> PcmEncoding.F64
            else -> throw ImportException(ImportError.UNSUPPORTED_FORMAT, "WAV format tag $tag, $bits bits")
        }
        if (channels < 1 || rate < 1000 || rate > 768_000 || blockAlign != channels * encoding.bytesPerSample) {
            throw ImportException(ImportError.CORRUPT, "inconsistent WAV fmt: $channels ch, $rate Hz, align $blockAlign")
        }
        return Triple(rate.toInt(), channels, encoding)
    }

    private fun ByteArray.ascii(at: Int) = String(this, at, 4, Charsets.US_ASCII)
    private fun ByteArray.u16(at: Int) = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
    private fun ByteArray.u32(at: Int): Long =
        (u16(at).toLong()) or (u16(at + 2).toLong() shl 16)

    private fun InputStream.readBytesExactly(n: Int): ByteArray {
        val out = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = read(out, read, n - read)
            if (r < 0) throw EOFException()
            read += r
        }
        return out
    }

    private fun InputStream.skipExactly(n: Long) {
        var left = n
        while (left > 0) {
            val skipped = skip(left)
            if (skipped > 0) {
                left -= skipped
            } else {
                if (read() < 0) throw EOFException()
                left--
            }
        }
    }
}
