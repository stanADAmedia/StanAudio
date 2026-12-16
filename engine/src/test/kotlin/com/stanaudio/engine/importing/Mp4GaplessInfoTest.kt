package com.stanaudio.engine.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.StandardOpenOption
import java.nio.channels.FileChannel

class Mp4GaplessInfoTest {

    private fun fixture(name: String) = File("src/androidTest/assets/fixtures/$name")

    private fun read(file: File) = FileChannel.open(file.toPath(), StandardOpenOption.READ).use { Mp4GaplessInfo.parse(it) }

    @Test
    fun readsPrimingAndDurationFromFfmpegM4a() {
        // ffmpeg AAC-LC, 48 kHz, exactly 1 s of audio: 1024 priming frames, then 48000 real frames.
        val info = read(fixture("aac_lc_48k_stereo.m4a"))
        assertNotNull(info)
        assertEquals(1024L, info!!.delayFrames(48_000))
        assertEquals(48_000L, info.durationFrames(48_000))
    }

    @Test
    fun nonMp4FilesGiveNull() {
        assertNull(read(fixture("mp3_cbr128_44k_stereo.mp3")))
        assertNull(read(fixture("wav_s16_44k_stereo.wav")))
        assertNull(read(fixture("garbage.mp3")))
    }
}
