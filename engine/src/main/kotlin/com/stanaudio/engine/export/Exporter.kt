package com.stanaudio.engine.export

import com.stanaudio.engine.NativeLibrary
import com.stanaudio.engine.playback.PlaybackClip
import com.stanaudio.engine.playback.TrackParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

/** Called from the render thread with 0…1; return false to cancel. */
fun interface ExportProgress {
    fun onProgress(fraction: Float): Boolean
}

enum class ExportFormat { WAV, MP3 }

/** Values match the native WavWriter encodings used by ExportJni.cpp. */
enum class WavEncoding(val nativeId: Int) { PCM_16(0), PCM_24(1), FLOAT_32(2) }

/** Output options (TRD FR-X2, FR-X2a). */
data class ExportOptions(
    val format: ExportFormat = ExportFormat.MP3,
    val sampleRate: Int = 44_100,
    val channels: Int = 2,
    val wavEncoding: WavEncoding = WavEncoding.PCM_16,
    val mp3Vbr: Boolean = false,
    val mp3BitrateKbps: Int = 320,
    val mp3VbrQuality: Int = 0,
    val normalize: Boolean = false,
    /** MP3 title tag (ID3v2). */
    val title: String = "",
)

data class ExportResult(val status: Status, val frames: Long, val limited: Boolean, val peakDb: Float) {
    enum class Status { OK, IO_ERROR, CANCELLED, EMPTY, INVALID_OPTIONS }
}

/** Offline mixdown of the project (TRD 5.5) into a file, with the same mixer as playback. */
object Exporter {
    init {
        NativeLibrary.ensureLoaded()
    }

    /**
     * Renders on a background thread. Cancelling the coroutine cancels the render and deletes [out].
     */
    suspend fun export(
        tracks: List<List<PlaybackClip>>,
        trackParams: List<TrackParams>,
        masterGainDb: Float,
        options: ExportOptions,
        out: File,
        onProgress: (Float) -> Unit = {},
    ): ExportResult = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        val clips = tracks.flatten()
        val result = nativeExport(
            IntArray(tracks.size) { tracks[it].size },
            LongArray(clips.size * 5).also { a ->
                clips.forEachIndexed { i, c ->
                    a[5 * i] = c.startFrame; a[5 * i + 1] = c.sourceOffsetFrames; a[5 * i + 2] = c.lengthFrames
                    a[5 * i + 3] = c.fadeInFrames; a[5 * i + 4] = c.fadeOutFrames
                }
            },
            FloatArray(clips.size) { clips[it].gainDb },
            IntArray(clips.size * 2) { if (it % 2 == 0) clips[it / 2].fadeInCurve else clips[it / 2].fadeOutCurve },
            clips.map { it.assetPath }.toTypedArray(),
            FloatArray(trackParams.size) { trackParams[it].gainDb },
            FloatArray(trackParams.size) { trackParams[it].pan },
            BooleanArray(trackParams.size) { trackParams[it].mute },
            BooleanArray(trackParams.size) { trackParams[it].solo },
            masterGainDb,
            out.absolutePath,
            options.format.ordinal,
            options.sampleRate,
            options.channels,
            options.wavEncoding.nativeId,
            options.mp3Vbr,
            options.mp3BitrateKbps,
            options.mp3VbrQuality,
            options.normalize,
            options.title,
            ExportProgress { fraction ->
                onProgress(fraction)
                context.isActive
            },
        )
        val status = ExportResult.Status.entries[result[0].toInt()]
        if (status == ExportResult.Status.CANCELLED) context.ensureActive()
        ExportResult(status, result[1], result[2] != 0L, result[3] / 1000f)
    }

    @JvmStatic private external fun nativeExport(
        clipCounts: IntArray, longs: LongArray, floats: FloatArray, ints: IntArray, paths: Array<String>,
        trackGains: FloatArray, trackPans: FloatArray, trackMutes: BooleanArray, trackSolos: BooleanArray,
        masterDb: Float, outPath: String, format: Int, sampleRate: Int, channels: Int, wavEncoding: Int,
        mp3Vbr: Boolean, mp3Bitrate: Int, mp3VbrQuality: Int, normalize: Boolean, title: String,
        progress: ExportProgress,
    ): LongArray
}
