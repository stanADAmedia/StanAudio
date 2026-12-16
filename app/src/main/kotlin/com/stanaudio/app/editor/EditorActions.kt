package com.stanaudio.app.editor

import com.stanaudio.app.timeline.TimeRegion
import com.stanaudio.app.timeline.TimelineActions
import com.stanaudio.app.export.ExportState
import com.stanaudio.core.model.ExportSettings
import com.stanaudio.core.model.FadeCurve
import com.stanaudio.core.model.RippleMode

/** Everything the editor screen can ask the view model to do. */
interface EditorActions : TimelineActions {
    fun import()
    fun back()
    fun undo()
    fun redo()
    fun renameProject(name: String)
    fun renameTrack(trackId: String, name: String)
    fun deleteTrack(trackId: String)
    fun deleteRegion()
    fun copySelection()
    fun cutSelection()
    fun paste()
    fun setExportSettings(settings: ExportSettings)
    fun export(settings: ExportSettings)
    fun exportAs(settings: ExportSettings, fileName: String)
    fun cancelExport()
    fun dismissExport()
    fun openExported(done: ExportState.Done)
    fun shareExported(done: ExportState.Done)
    fun addTrack()
    fun cancelImport(jobId: String)
    fun setTrackGain(trackId: String, gainDb: Double)
    fun setTrackPan(trackId: String, pan: Double)
    fun setTrackMute(trackId: String, mute: Boolean)
    fun setTrackSolo(trackId: String, solo: Boolean)
    fun setMasterGain(gainDb: Double)
    fun togglePlay()
    fun stop()
    fun toStart()
    fun setSnapEnabled(enabled: Boolean)
    fun setRippleMode(mode: RippleMode)
    fun splitAtCursor()
    fun duplicateClip(clipId: String)
    fun deleteClip(clipId: String)
    fun setClipGain(clipId: String, gainDb: Double)
    fun setFadeInCurve(clipId: String, curve: FadeCurve)
    fun setFadeOutCurve(clipId: String, curve: FadeCurve)
    fun resetFades(clipId: String)
}

/** Forwards [EditorActions] to the view model; [onImport] opens the system file picker. */
class ViewModelEditorActions(
    private val vm: EditorViewModel,
    private val onImport: () -> Unit,
    private val onExport: (ExportSettings) -> Unit,
    private val onExportAs: (ExportSettings, String) -> Unit,
    private val onOpen: (ExportState.Done) -> Unit,
    private val onShare: (ExportState.Done) -> Unit,
) : EditorActions {
    override fun import() = onImport()
    override fun setExportSettings(settings: ExportSettings) = vm.setExportSettings(settings)
    override fun export(settings: ExportSettings) = onExport(settings)
    override fun exportAs(settings: ExportSettings, fileName: String) = onExportAs(settings, fileName)
    override fun cancelExport() = vm.cancelExport()
    override fun dismissExport() = vm.dismissExport()
    override fun openExported(done: ExportState.Done) = onOpen(done)
    override fun shareExported(done: ExportState.Done) = onShare(done)
    override fun back() = vm.closeProject()
    override fun undo() = vm.undo()
    override fun redo() = vm.redo()
    override fun renameProject(name: String) { vm.project.value?.let { vm.renameProject(it.id, name) } }
    override fun renameTrack(trackId: String, name: String) { vm.renameTrack(trackId, name) }
    override fun deleteTrack(trackId: String) = vm.deleteTrack(trackId)
    override fun deleteRegion() = vm.deleteRegion()
    override fun copySelection() = vm.copySelection()
    override fun cutSelection() = vm.cutSelection()
    override fun paste() = vm.paste()
    override fun selectRegion(region: TimeRegion?) = vm.selectRegion(region)
    override fun addTrack() = vm.addTrack()
    override fun cancelImport(jobId: String) = vm.cancelImport(jobId)
    override fun setTrackGain(trackId: String, gainDb: Double) { vm.setTrackGain(trackId, gainDb) }
    override fun setTrackPan(trackId: String, pan: Double) { vm.setTrackPan(trackId, pan) }
    override fun setTrackMute(trackId: String, mute: Boolean) { vm.setTrackMute(trackId, mute) }
    override fun setTrackSolo(trackId: String, solo: Boolean) { vm.setTrackSolo(trackId, solo) }
    override fun setMasterGain(gainDb: Double) { vm.setMasterGain(gainDb) }
    override fun togglePlay() = vm.togglePlay()
    override fun stop() = vm.stop()
    override fun toStart() = vm.toStart()
    override fun setSnapEnabled(enabled: Boolean) = vm.setSnapEnabled(enabled)
    override fun setRippleMode(mode: RippleMode) = vm.setRippleMode(mode)
    override fun splitAtCursor() = vm.splitAtCursor()
    override fun duplicateClip(clipId: String) = vm.duplicateClip(clipId)
    override fun deleteClip(clipId: String) = vm.deleteClip(clipId)
    override fun setClipGain(clipId: String, gainDb: Double) { vm.setClipGain(clipId, gainDb) }
    override fun setFadeInCurve(clipId: String, curve: FadeCurve) { vm.setFadeInCurve(clipId, curve) }
    override fun setFadeOutCurve(clipId: String, curve: FadeCurve) { vm.setFadeOutCurve(clipId, curve) }
    override fun resetFades(clipId: String) { vm.resetFades(clipId) }
    override fun seek(frame: Long) = vm.seek(frame)
    override fun selectTrack(trackId: String) = vm.selectTrack(trackId)
    override fun selectClip(clipId: String?) = vm.selectClip(clipId)
    override fun moveClip(clipId: String, toTrackId: String, startFrame: Long) = vm.moveClip(clipId, toTrackId, startFrame)
    override fun trimClipStart(clipId: String, startFrame: Long) { vm.trimClipStart(clipId, startFrame) }
    override fun trimClipEnd(clipId: String, endFrame: Long) { vm.trimClipEnd(clipId, endFrame) }
    override fun setFadeIn(clipId: String, lengthFrames: Long) { vm.setFadeIn(clipId, lengthFrames) }
    override fun setFadeOut(clipId: String, lengthFrames: Long) { vm.setFadeOut(clipId, lengthFrames) }
}
