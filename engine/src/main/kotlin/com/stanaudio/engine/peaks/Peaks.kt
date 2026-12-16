package com.stanaudio.engine.peaks

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Waveform overview read from a `.peaks` file (format documented in Peaks.h).
 * Each level holds min/max pairs; values are 16-bit sample values, all channels combined.
 */
class Peaks(val sampleRate: Int, val totalFrames: Long, val levels: List<Level>) {

    class Level(val framesPerBin: Int, val minMax: ShortArray) {
        val binCount: Int get() = minMax.size / 2
        fun min(bin: Int): Short = minMax[2 * bin]
        fun max(bin: Int): Short = minMax[2 * bin + 1]
    }

    /** The coarsest level that still has at least one bin per [framesPerPixel] frames. */
    fun levelFor(framesPerPixel: Double): Level =
        levels.lastOrNull { it.framesPerBin <= framesPerPixel } ?: levels.first()

    companion object {
        private const val MAGIC = 0x4B504153 // "SAPK" little-endian

        fun read(file: File): Peaks = parse(file.readBytes())

        fun parse(bytes: ByteArray): Peaks {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(buf.int == MAGIC) { "not a peaks file" }
            val version = buf.short.toInt()
            require(version == 1) { "unsupported peaks version $version" }
            buf.short // reserved
            val sampleRate = buf.int
            val totalFrames = buf.long
            val levelCount = buf.int
            require(levelCount in 1..16) { "bad level count $levelCount" }
            val headers = List(levelCount) { buf.int to buf.int }
            val levels = headers.map { (framesPerBin, bins) ->
                val data = ShortArray(bins * 2)
                buf.asShortBuffer().get(data)
                buf.position(buf.position() + data.size * 2)
                Level(framesPerBin, data)
            }
            return Peaks(sampleRate, totalFrames, levels)
        }
    }
}
