package com.stanaudio.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Project-wide constants from the TRD (sections 1.1 and 5.1). */
object ProjectLimits {
    const val MAX_TRACKS = 5
    const val SAMPLE_RATE = 44_100
    const val CHANNELS = 2
    const val SCHEMA_VERSION = 1

    /** Gains at or below this are silence ("−∞" on the faders); matches the engine's kSilenceDb. */
    const val MIN_GAIN_DB = -96.0
    const val MAX_TRACK_GAIN_DB = 6.0 // FR-T4, FR-T6
    const val MAX_CLIP_GAIN_DB = 12.0 // FR-E10c

    /** FR-E10a: a clip is at least 10 ms long. */
    const val MIN_CLIP_FRAMES = SAMPLE_RATE / 100L
}

/** Root of `project.json` (TRD 6.2). All positions and lengths are in frames at [sampleRate]. */
@Serializable
data class Project(
    val schemaVersion: Int = ProjectLimits.SCHEMA_VERSION,
    val id: String,
    val name: String,
    val sampleRate: Int = ProjectLimits.SAMPLE_RATE,
    val createdAt: String,
    val updatedAt: String,
    val masterGainDb: Double = 0.0,
    val assets: List<Asset> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val exportSettings: ExportSettings = ExportSettings(),
)

/** An imported file, converted to the project format (WAV 16-bit, 44.1 kHz, stereo). */
@Serializable
data class Asset(
    val id: String,
    val originalName: String,
    val contentHash: String,
    val lengthFrames: Long,
    val file: String,
)

@Serializable
data class Track(
    val id: String,
    val name: String,
    val gainDb: Double = 0.0,
    /** −1.0 = full left, 0.0 = centre, +1.0 = full right. */
    val pan: Double = 0.0,
    val mute: Boolean = false,
    val solo: Boolean = false,
    val clips: List<Clip> = emptyList(),
)

/** A non-destructive window onto an [Asset], placed on a track. Clips may overlap. */
@Serializable
data class Clip(
    val id: String,
    val assetId: String,
    val startFrame: Long,
    val sourceOffsetFrames: Long = 0,
    val lengthFrames: Long,
    val gainDb: Double = 0.0,
    val fadeIn: Fade = Fade(),
    val fadeOut: Fade = Fade(),
    val zOrder: Int = 0,
) {
    val endFrame: Long get() = startFrame + lengthFrames
}

@Serializable
data class Fade(
    val lengthFrames: Long = 0,
    val curve: FadeCurve = FadeCurve.S_CURVE,
)

@Serializable
enum class FadeCurve { LINEAR, LOGARITHMIC, S_CURVE }

/** Export options (TRD FR-X2 / FR-X2a). Defaults are the "standard parameters". */
@Serializable
data class ExportSettings(
    val format: ExportFormat = ExportFormat.MP3,
    val sampleRate: Int = 44_100,
    val wavBitDepth: WavBitDepth = WavBitDepth.PCM_16,
    val mp3Mode: Mp3Mode = Mp3Mode.CBR,
    /** kbps, used when [mp3Mode] is CBR: 128, 192, 256 or 320. */
    val mp3Bitrate: Int = 320,
    /** VBR quality, used when [mp3Mode] is VBR: 0 (V0) or 2 (V2). */
    val mp3VbrQuality: Int = 0,
    val channels: Int = 2,
    val normalize: Boolean = false,
) {
    companion object {
        val SAMPLE_RATES = listOf(44_100, 48_000)
        val MP3_CBR_BITRATES = listOf(128, 192, 256, 320)
        val MP3_VBR_QUALITIES = listOf(0, 2)
    }
}

@Serializable
enum class ExportFormat { WAV, MP3 }

@Serializable
enum class WavBitDepth {
    @SerialName("16") PCM_16,
    @SerialName("24") PCM_24,
    @SerialName("32f") FLOAT_32,
}

@Serializable
enum class Mp3Mode { CBR, VBR }
