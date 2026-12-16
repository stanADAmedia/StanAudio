package com.stanaudio.core.model

/**
 * Automatic crossfades (two clips overlapping on one track): over the overlap the earlier clip fades
 * out and the later one fades in, equal-power, so there is no dip in loudness. A clip lying entirely
 * inside another one is not crossfaded (they are simply mixed).
 */
object Crossfades {

    data class Lengths(val inFrames: Long, val outFrames: Long)

    /** Crossfade lengths per clip id on [track]; clips without crossfades are absent. */
    fun of(track: Track): Map<String, Lengths> {
        val inLen = HashMap<String, Long>()
        val outLen = HashMap<String, Long>()
        val clips = track.clips.sortedWith(compareBy({ it.startFrame }, { it.id }))
        for (i in clips.indices) {
            val a = clips[i]
            for (j in i + 1 until clips.size) {
                val b = clips[j]
                if (b.startFrame >= a.endFrame) break // sorted by start: nothing later overlaps a
                if (b.startFrame == a.startFrame || b.endFrame <= a.endFrame) continue // same start or nested
                val overlap = a.endFrame - b.startFrame
                outLen[a.id] = maxOf(outLen[a.id] ?: 0, overlap)
                inLen[b.id] = maxOf(inLen[b.id] ?: 0, overlap)
            }
        }
        return (inLen.keys + outLen.keys).associateWith { Lengths(inLen[it] ?: 0, outLen[it] ?: 0) }
    }
}

/** What moves along with a clip that is dragged or deleted ("сцепка"). */
enum class RippleMode {
    /** Only the clip itself. */
    CLIP,

    /** The clip and every later clip on its track. */
    TRACK,

    /** The clip and every later clip on all tracks. */
    ALL,
}
