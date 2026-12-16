package com.stanaudio.engine.peaks

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PeaksTest {

    private fun file(levels: List<Pair<Int, ShortArray>>): ByteArray {
        val size = 24 + levels.size * 8 + levels.sumOf { it.second.size * 2 }
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("SAPK".toByteArray()).putShort(1).putShort(0).putInt(44100).putLong(1000).putInt(levels.size)
        levels.forEach { (fpb, data) -> b.putInt(fpb).putInt(data.size / 2) }
        levels.forEach { (_, data) -> data.forEach { b.putShort(it) } }
        return b.array()
    }

    @Test
    fun parsesLevelsAndPicksResolution() {
        val peaks = Peaks.parse(
            file(
                listOf(
                    256 to shortArrayOf(-1, 1, -2, 2, -3, 3, -4, 4),
                    1024 to shortArrayOf(-4, 4),
                ),
            ),
        )
        assertEquals(44100, peaks.sampleRate)
        assertEquals(1000L, peaks.totalFrames)
        assertEquals(4, peaks.levels[0].binCount)
        assertEquals((-3).toShort(), peaks.levels[0].min(2))
        assertEquals(4.toShort(), peaks.levels[1].max(0))
        assertEquals(256, peaks.levelFor(100.0).framesPerBin) // finer than any level: use the finest
        assertEquals(256, peaks.levelFor(500.0).framesPerBin)
        assertEquals(1024, peaks.levelFor(5000.0).framesPerBin)
    }
}
