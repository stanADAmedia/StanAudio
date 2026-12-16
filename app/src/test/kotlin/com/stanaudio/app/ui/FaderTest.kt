package com.stanaudio.app.ui

import com.stanaudio.core.model.ProjectLimits
import org.junit.Assert.assertEquals
import org.junit.Test

class FaderTest {
    @Test
    fun faderLaw() {
        assertEquals(ProjectLimits.MIN_GAIN_DB, Fader.toDb(0f), 0.0)
        assertEquals(6.0, Fader.toDb(1f), 0.0)
        assertEquals(-60.0, Fader.toDb(0.0001f), 0.0)
        assertEquals(0.0, Fader.toDb(Fader.toPosition(0.0)), 0.0)
        assertEquals(-12.5, Fader.toDb(Fader.toPosition(-12.5)), 0.0) // round trip on 0.5 dB steps
        assertEquals(0f, Fader.toPosition(ProjectLimits.MIN_GAIN_DB))
        assertEquals(12.0, Fader.toDb(1f, maxDb = 12.0), 0.0)
    }

    @Test
    fun labels() {
        assertEquals("−∞ dB", Fader.formatDb(-96.0))
        assertEquals("0.0 dB", Fader.formatDb(0.0))
        assertEquals("+1.5 dB", Fader.formatDb(1.5))
        assertEquals("−12.0 dB", Fader.formatDb(-12.0))
        assertEquals("C", Fader.formatPan(0.0))
        assertEquals("L50", Fader.formatPan(-0.5))
        assertEquals("R100", Fader.formatPan(1.0))
        assertEquals(0.0, Fader.snapPan(0.03f), 0.0)
        assertEquals(0.25, Fader.snapPan(0.251f), 0.0)
    }

    @Test
    fun time() {
        assertEquals("0:00.0", formatTime(0))
        assertEquals("1:05.3", formatTime(44100L * 65 + 44100 * 3 / 10))
        assertEquals("61:00.0", formatTime(44100L * 3660))
    }
}
