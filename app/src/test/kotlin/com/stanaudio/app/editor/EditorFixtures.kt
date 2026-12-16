package com.stanaudio.app.editor

import com.stanaudio.app.playback.PlaybackController
import com.stanaudio.core.model.Asset
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.Fade
import com.stanaudio.core.model.FadeCurve
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.Track
import com.stanaudio.engine.peaks.Peaks
import kotlin.math.abs
import kotlin.math.sin

/** A small demo project with waveforms, for screenshots and UI tests. */
object EditorFixtures {
    const val SR = 44_100L

    val project = Project(
        id = "demo", name = "Demo song", createdAt = "", updatedAt = "",
        assets = listOf(
            Asset("drums", "drums.wav", "h1", 20 * SR, "assets/drums.wav"),
            Asset("bass", "bass_line.mp3", "h2", 16 * SR, "assets/bass.wav"),
            Asset("vox", "vocals_take3.m4a", "h3", 12 * SR, "assets/vox.wav"),
        ),
        tracks = listOf(
            Track("t1", "Drums", clips = listOf(Clip("c1", "drums", startFrame = 0, lengthFrames = 20 * SR))),
            Track(
                "t2", "Bass", gainDb = -3.0, pan = -0.3,
                clips = listOf(
                    Clip("c2", "bass", startFrame = 2 * SR, lengthFrames = 8 * SR, fadeIn = Fade(SR, FadeCurve.S_CURVE)),
                    Clip("c3", "bass", startFrame = 11 * SR, sourceOffsetFrames = 8 * SR, lengthFrames = 8 * SR,
                        fadeOut = Fade(2 * SR, FadeCurve.LOGARITHMIC), gainDb = 4.0),
                ),
            ),
            Track(
                "t3", "Vocals", solo = true,
                clips = listOf(Clip("c4", "vox", startFrame = 4 * SR, lengthFrames = 12 * SR,
                    fadeIn = Fade(SR / 2), fadeOut = Fade(SR, FadeCurve.LINEAR))),
            ),
            Track("t4", "Guitar", mute = true),
        ),
    )

    /** Synthetic waveform overview: a decaying beat pattern. */
    fun peaks(frames: Long, seed: Int): Peaks {
        val levels = listOf(256, 1024, 4096, 16384).map { fpb ->
            val bins = ((frames + fpb - 1) / fpb).toInt()
            val data = ShortArray(bins * 2)
            for (b in 0 until bins) {
                val t = b.toDouble() * fpb / SR
                val env = 0.25 + 0.6 * abs(sin(t * (1.3 + seed * 0.4)))
                val v = (env * 30_000).toInt()
                data[2 * b] = (-v).toShort()
                data[2 * b + 1] = v.toShort()
            }
            Peaks.Level(fpb, data)
        }
        return Peaks(44_100, frames, levels)
    }

    val allPeaks = mapOf(
        "drums" to peaks(20 * SR, 1),
        "bass" to peaks(16 * SR, 2),
        "vox" to peaks(12 * SR, 3),
    )

    fun state(
        selectedClipId: String? = null,
        playhead: Long = 6 * SR,
        region: com.stanaudio.app.timeline.TimeRegion? = null,
        playing: Boolean = false,
    ) = EditorUiState(
        project = project,
        selectedTrackId = "t2",
        selectedClipId = selectedClipId,
        snapEnabled = true,
        canSplit = true,
        peaks = allPeaks,
        jobs = emptyList(),
        transport = PlaybackController.State(playing = playing, positionFrames = playhead, lengthFrames = 20 * SR),
        meters = floatArrayOf(0.7f, 0.5f, 0.9f, 0f, 0f, 0.85f),
        canUndo = true,
        canRedo = false,
        region = region,
    )
}

/** Records the editor's calls for assertions. */
class RecordingActions : EditorActions {
    val calls = mutableListOf<String>()
    private fun log(s: String) { calls += s }
    override fun import() = log("import")
    override fun back() = log("back")
    override fun undo() = log("undo")
    override fun redo() = log("redo")
    override fun renameProject(name: String) = log("renameProject $name")
    override fun renameTrack(trackId: String, name: String) = log("renameTrack $trackId $name")
    override fun deleteTrack(trackId: String) = log("deleteTrack $trackId")
    override fun deleteRegion() = log("deleteRegion")
    override fun copySelection() = log("copy")
    override fun cutSelection() = log("cut")
    override fun paste() = log("paste")
    override fun setExportSettings(settings: com.stanaudio.core.model.ExportSettings) = log("exportSettings $settings")
    override fun export(settings: com.stanaudio.core.model.ExportSettings) = log("export ${settings.format}")
    override fun exportAs(settings: com.stanaudio.core.model.ExportSettings, fileName: String) = log("exportAs $fileName")
    override fun cancelExport() = log("cancelExport")
    override fun dismissExport() = log("dismissExport")
    override fun openExported(done: com.stanaudio.app.export.ExportState.Done) = log("open ${done.fileName}")
    override fun shareExported(done: com.stanaudio.app.export.ExportState.Done) = log("share ${done.fileName}")
    override fun selectRegion(region: com.stanaudio.app.timeline.TimeRegion?) =
        log("region " + (region?.let { "${it.start} ${it.end} ${it.trackIds.sorted()}" } ?: "null"))
    override fun addTrack() = log("addTrack")
    override fun cancelImport(jobId: String) = log("cancelImport $jobId")
    override fun setTrackGain(trackId: String, gainDb: Double) = log("trackGain $trackId $gainDb")
    override fun setTrackPan(trackId: String, pan: Double) = log("trackPan $trackId $pan")
    override fun setTrackMute(trackId: String, mute: Boolean) = log("mute $trackId $mute")
    override fun setTrackSolo(trackId: String, solo: Boolean) = log("solo $trackId $solo")
    override fun setMasterGain(gainDb: Double) = log("master $gainDb")
    override fun togglePlay() = log("togglePlay")
    override fun stop() = log("stop")
    override fun toStart() = log("toStart")
    override fun setSnapEnabled(enabled: Boolean) = log("snap $enabled")
    override fun setRippleMode(mode: com.stanaudio.core.model.RippleMode) = log("ripple $mode")
    override fun splitAtCursor() = log("split")
    override fun duplicateClip(clipId: String) = log("duplicate $clipId")
    override fun deleteClip(clipId: String) = log("delete $clipId")
    override fun setClipGain(clipId: String, gainDb: Double) = log("clipGain $clipId $gainDb")
    override fun setFadeInCurve(clipId: String, curve: FadeCurve) = log("fadeInCurve $clipId $curve")
    override fun setFadeOutCurve(clipId: String, curve: FadeCurve) = log("fadeOutCurve $clipId $curve")
    override fun resetFades(clipId: String) = log("resetFades $clipId")
    override fun seek(frame: Long) = log("seek $frame")
    override fun selectTrack(trackId: String) = log("selectTrack $trackId")
    override fun selectClip(clipId: String?) = log("selectClip $clipId")
    override fun moveClip(clipId: String, toTrackId: String, startFrame: Long) = log("move $clipId $toTrackId $startFrame")
    override fun trimClipStart(clipId: String, startFrame: Long) = log("trimStart $clipId $startFrame")
    override fun trimClipEnd(clipId: String, endFrame: Long) = log("trimEnd $clipId $endFrame")
    override fun setFadeIn(clipId: String, lengthFrames: Long) = log("fadeIn $clipId $lengthFrames")
    override fun setFadeOut(clipId: String, lengthFrames: Long) = log("fadeOut $clipId $lengthFrames")
}
