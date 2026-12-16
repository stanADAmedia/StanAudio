package com.stanaudio.app.ui

import com.stanaudio.core.model.ProjectLimits
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Fader law: slider position 0…1 ↔ gain in dB. Position 0 is silence ("−∞"); the rest is linear in dB
 * from −60 dB to the maximum, in 0.5 dB steps (FR-T4).
 */
object Fader {
    const val BOTTOM_DB = -60.0

    fun toDb(position: Float, maxDb: Double = ProjectLimits.MAX_TRACK_GAIN_DB): Double {
        if (position <= 0f) return ProjectLimits.MIN_GAIN_DB
        val db = BOTTOM_DB + position * (maxDb - BOTTOM_DB)
        return ((db * 2).roundToLong() / 2.0).coerceIn(BOTTOM_DB, maxDb)
    }

    fun toPosition(db: Double, maxDb: Double = ProjectLimits.MAX_TRACK_GAIN_DB): Float =
        if (db < BOTTOM_DB) 0f else ((db - BOTTOM_DB) / (maxDb - BOTTOM_DB)).toFloat().coerceIn(0f, 1f)

    fun formatDb(db: Double): String = when {
        db < BOTTOM_DB -> "−∞ dB"
        abs(db) < 0.05 -> "0.0 dB"
        db > 0 -> String.format(Locale.ROOT, "+%.1f dB", db)
        else -> String.format(Locale.ROOT, "−%.1f dB", -db)
    }

    /** Pan −1…+1 → "L50", "C", "R100". */
    fun formatPan(pan: Double): String {
        val percent = (pan * 100).roundToInt()
        return when {
            percent == 0 -> "C"
            percent < 0 -> "L${-percent}"
            else -> "R$percent"
        }
    }

    /** Snaps pan to the centre when close, so it is easy to hit with a finger. */
    fun snapPan(pan: Float): Double = if (abs(pan) < 0.04f) 0.0 else (pan * 100).roundToInt() / 100.0
}

/** Frames → "m:ss.t" (e.g. 1:05.3). */
fun formatTime(frames: Long, sampleRate: Int = ProjectLimits.SAMPLE_RATE): String {
    val tenths = frames * 10 / sampleRate
    return String.format(Locale.ROOT, "%d:%02d.%d", tenths / 600, tenths / 10 % 60, tenths % 10)
}
