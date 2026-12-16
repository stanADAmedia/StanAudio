package com.stanaudio.app.export

import com.stanaudio.core.model.ExportSettings
import com.stanaudio.core.model.Mp3Mode
import com.stanaudio.core.model.WavBitDepth
import com.stanaudio.engine.export.ExportFormat
import com.stanaudio.engine.export.ExportOptions
import com.stanaudio.engine.export.WavEncoding
import com.stanaudio.core.model.ExportFormat as ModelFormat

/** Translates the project's export settings (TRD FR-X2, FR-X2a) into engine options and file names. */
object ExportSpec {

    fun options(settings: ExportSettings, title: String) = ExportOptions(
        format = if (settings.format == ModelFormat.WAV) ExportFormat.WAV else ExportFormat.MP3,
        sampleRate = settings.sampleRate,
        channels = settings.channels,
        wavEncoding = when (settings.wavBitDepth) {
            WavBitDepth.PCM_16 -> WavEncoding.PCM_16
            WavBitDepth.PCM_24 -> WavEncoding.PCM_24
            WavBitDepth.FLOAT_32 -> WavEncoding.FLOAT_32
        },
        mp3Vbr = settings.mp3Mode == Mp3Mode.VBR,
        mp3BitrateKbps = settings.mp3Bitrate,
        mp3VbrQuality = settings.mp3VbrQuality,
        normalize = settings.normalize,
        title = title,
    )

    fun extension(settings: ExportSettings) = if (settings.format == ModelFormat.WAV) "wav" else "mp3"

    fun mimeType(settings: ExportSettings) = if (settings.format == ModelFormat.WAV) "audio/wav" else "audio/mpeg"

    /** A safe file name from the project name: no path separators or characters file systems reject. */
    fun baseName(projectName: String): String {
        val cleaned = projectName
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .trim()
            .trim('.')
            .take(80)
        return cleaned.ifBlank { "StanAudio" }
    }

    fun fileName(projectName: String, settings: ExportSettings) = "${baseName(projectName)}.${extension(settings)}"

    /** Localised unit labels for [summary]. */
    data class Units(val stereo: String, val mono: String, val kbps: String = "kbps", val khz: String = "kHz", val float: String = "float")

    fun rateLabel(rate: Int, units: Units) = (if (rate == 48_000) "48" else "44.1") + " " + units.khz

    /** One line describing the chosen settings, e.g. "MP3 · 320 kbps · 44.1 kHz · stereo". */
    fun summary(settings: ExportSettings, stereo: String, mono: String): String = summary(settings, Units(stereo, mono))

    fun summary(settings: ExportSettings, units: Units): String = buildList {
        if (settings.format == ModelFormat.WAV) {
            add("WAV")
            add(
                when (settings.wavBitDepth) {
                    WavBitDepth.PCM_16 -> "16-bit"
                    WavBitDepth.PCM_24 -> "24-bit"
                    WavBitDepth.FLOAT_32 -> "32-bit ${units.float}"
                },
            )
        } else {
            add("MP3")
            add(if (settings.mp3Mode == Mp3Mode.VBR) "VBR V${settings.mp3VbrQuality}" else "${settings.mp3Bitrate} ${units.kbps}")
        }
        add(rateLabel(settings.sampleRate, units))
        add(if (settings.channels == 1) units.mono else units.stereo)
    }.joinToString(" · ")
}
