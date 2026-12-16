package com.stanaudio.engine.playback

import com.stanaudio.engine.NativeLibrary
import java.io.Closeable

/** One clip as the native mixer needs it. Positions and lengths are in project frames (44.1 kHz). */
data class PlaybackClip(
    val assetPath: String,
    val startFrame: Long,
    val sourceOffsetFrames: Long,
    val lengthFrames: Long,
    val gainDb: Float,
    val fadeInFrames: Long,
    val fadeOutFrames: Long,
    /** 0 = linear, 1 = logarithmic, 2 = S-curve (FadeCurve ordinal). */
    val fadeInCurve: Int,
    val fadeOutCurve: Int,
    /** Automatic crossfades with overlapping clips on the same track (equal-power). */
    val crossfadeInFrames: Long = 0,
    val crossfadeOutFrames: Long = 0,
) {
    /** Packs the clip's numbers in the order LayoutJni.h reads them. */
    internal fun writeLongs(out: LongArray, index: Int) {
        val o = index * LONGS
        out[o] = startFrame; out[o + 1] = sourceOffsetFrames; out[o + 2] = lengthFrames
        out[o + 3] = fadeInFrames; out[o + 4] = fadeOutFrames
        out[o + 5] = crossfadeInFrames; out[o + 6] = crossfadeOutFrames
    }

    companion object {
        /** Must match kLongsPerClip in LayoutJni.h. */
        internal const val LONGS = 7
    }
}

data class TrackParams(val gainDb: Float, val pan: Float, val mute: Boolean, val solo: Boolean)

/**
 * Real-time playback of the project through the native mixer (TRD 5.4).
 * Call from the main thread. Parameter changes are heard immediately, without rebuilding the layout.
 */
class PlaybackEngine : Closeable {

    private var handle = nativeCreate()
    private val peaks = FloatArray(MAX_TRACKS + 1)

    /** Replaces the clip arrangement. [tracks] has at most [MAX_TRACKS] entries. */
    fun setLayout(tracks: List<List<PlaybackClip>>) {
        require(tracks.size <= MAX_TRACKS)
        val clips = tracks.flatten()
        val longs = LongArray(clips.size * PlaybackClip.LONGS)
        val floats = FloatArray(clips.size)
        val ints = IntArray(clips.size * 2)
        clips.forEachIndexed { i, c ->
            c.writeLongs(longs, i)
            floats[i] = c.gainDb
            ints[2 * i] = c.fadeInCurve
            ints[2 * i + 1] = c.fadeOutCurve
        }
        nativeSetLayout(
            handle,
            IntArray(tracks.size) { tracks[it].size },
            longs,
            floats,
            ints,
            clips.map { it.assetPath }.toTypedArray(),
        )
    }

    fun setTrackParams(track: Int, params: TrackParams) =
        nativeSetTrackParams(handle, track, params.gainDb, params.pan, params.mute, params.solo)

    fun setMasterGain(gainDb: Float) = nativeSetMasterGain(handle, gainDb)

    /** Starts playback (from the start if at the end). Returns false if the audio output could not open. */
    fun play(): Boolean = nativePlay(handle)

    /** Pauses with a short fade-out; the position becomes what the listener heard last. */
    fun pause() = nativePause(handle)

    fun seek(frame: Long) = nativeSeek(handle, frame)

    /** Frame the listener hears now (latency-compensated while playing). */
    val position: Long get() = nativePosition(handle)

    /** False again once playback reaches the end of the project. */
    val isPlaying: Boolean get() = nativeIsPlaying(handle)

    /** Closes the audio output (app in background). play() reopens it. */
    fun releaseOutput() = nativeReleaseOutput(handle)

    /** Linear peak levels since the last call: tracks 0…4, then master (index 5). */
    fun takePeaks(): FloatArray {
        nativeTakePeaks(handle, peaks)
        return peaks.copyOf()
    }

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    companion object {
        const val MAX_TRACKS = 5
        const val MASTER = MAX_TRACKS

        init {
            NativeLibrary.ensureLoaded()
        }

        @JvmStatic private external fun nativeCreate(): Long
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeSetLayout(
            handle: Long, clipCounts: IntArray, longs: LongArray, floats: FloatArray, ints: IntArray, paths: Array<String>,
        )
        @JvmStatic private external fun nativeSetTrackParams(
            handle: Long, track: Int, gainDb: Float, pan: Float, mute: Boolean, solo: Boolean,
        )
        @JvmStatic private external fun nativeSetMasterGain(handle: Long, gainDb: Float)
        @JvmStatic private external fun nativePlay(handle: Long): Boolean
        @JvmStatic private external fun nativePause(handle: Long)
        @JvmStatic private external fun nativeSeek(handle: Long, frame: Long)
        @JvmStatic private external fun nativePosition(handle: Long): Long
        @JvmStatic private external fun nativeIsPlaying(handle: Long): Boolean
        @JvmStatic private external fun nativeReleaseOutput(handle: Long)
        @JvmStatic private external fun nativeTakePeaks(handle: Long, out: FloatArray)
    }
}
