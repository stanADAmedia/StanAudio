package com.stanaudio.app.editor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stanaudio.app.R
import com.stanaudio.app.importing.ImportManager
import com.stanaudio.app.playback.PlaybackController
import com.stanaudio.core.model.FadeCurve
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.ProjectStore
import com.stanaudio.core.model.Track
import com.stanaudio.engine.peaks.Peaks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID

/** Holds the open project, plays it and runs imports into it. Project list/management arrives in M4. */
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val store = ProjectStore(File(application.filesDir, "projects"))
    private val editLock = Mutex()
    private var pendingSave: Job? = null

    private val _project = MutableStateFlow<Project?>(null)
    val project: StateFlow<Project?> = _project.asStateFlow()

    private val _selectedTrackId = MutableStateFlow<String?>(null)
    val selectedTrackId: StateFlow<String?> = _selectedTrackId.asStateFlow()

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    /** Magnetic snapping on/off (FR-E4); a view setting, not part of the project. */
    private val _snapEnabled = MutableStateFlow(true)
    val snapEnabled: StateFlow<Boolean> = _snapEnabled.asStateFlow()

    private val _peaks = MutableStateFlow<Map<String, Peaks>>(emptyMap())
    val peaks: StateFlow<Map<String, Peaks>> = _peaks.asStateFlow()

    val playback = PlaybackController(application, store, viewModelScope)

    val imports = ImportManager(
        context = application,
        store = store,
        scope = viewModelScope,
        currentProject = { _project.value },
        updateProject = { transform -> edit(transform) },
    )

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { store.mostRecent() ?: newProject().also(store::save) }
            setProject(loaded)
            _selectedTrackId.value = loaded.tracks.firstOrNull()?.id
        }
    }

    // --- Tracks -------------------------------------------------------------------------------

    fun selectTrack(trackId: String) {
        _selectedTrackId.value = trackId
    }

    fun addTrack() {
        val id = UUID.randomUUID().toString()
        launchEdit { p -> if (ProjectEditor.canAddTrack(p)) ProjectEditor.addTrack(p, id, trackName(p.tracks.size + 1)) else p }
            .invokeOnCompletion { if (_project.value?.tracks?.any { it.id == id } == true) _selectedTrackId.value = id }
    }

    fun setTrackGain(trackId: String, gainDb: Double) = launchEdit { ProjectEditor.setTrackGain(it, trackId, gainDb) }
    fun setTrackPan(trackId: String, pan: Double) = launchEdit { ProjectEditor.setTrackPan(it, trackId, pan) }
    fun setTrackMute(trackId: String, mute: Boolean) = launchEdit { ProjectEditor.setTrackMute(it, trackId, mute) }
    fun setTrackSolo(trackId: String, solo: Boolean) = launchEdit { ProjectEditor.setTrackSolo(it, trackId, solo) }
    fun setMasterGain(gainDb: Double) = launchEdit { ProjectEditor.setMasterGain(it, gainDb) }

    // --- Clips (TRD 4.4) ----------------------------------------------------------------------

    fun selectClip(clipId: String?) {
        _selectedClipId.value = clipId
        val p = _project.value ?: return
        if (clipId != null) ProjectEditor.findClip(p, clipId)?.let { _selectedTrackId.value = it.track.id }
    }

    fun setSnapEnabled(enabled: Boolean) {
        _snapEnabled.value = enabled
    }

    fun moveClip(clipId: String, toTrackId: String, startFrame: Long) {
        _selectedTrackId.value = toTrackId
        launchEdit { ProjectEditor.moveClip(it, clipId, toTrackId, startFrame) }
    }

    fun trimClipStart(clipId: String, startFrame: Long) = launchEdit { ProjectEditor.trimClipStart(it, clipId, startFrame) }
    fun trimClipEnd(clipId: String, endFrame: Long) = launchEdit { ProjectEditor.trimClipEnd(it, clipId, endFrame) }
    fun setFadeIn(clipId: String, lengthFrames: Long) = launchEdit { ProjectEditor.setFadeIn(it, clipId, lengthFrames) }
    fun setFadeOut(clipId: String, lengthFrames: Long) = launchEdit { ProjectEditor.setFadeOut(it, clipId, lengthFrames) }
    fun setFadeInCurve(clipId: String, curve: FadeCurve) = launchEdit { p ->
        ProjectEditor.findClip(p, clipId)?.let { ProjectEditor.setFadeIn(p, clipId, it.clip.fadeIn.lengthFrames, curve) } ?: p
    }
    fun setFadeOutCurve(clipId: String, curve: FadeCurve) = launchEdit { p ->
        ProjectEditor.findClip(p, clipId)?.let { ProjectEditor.setFadeOut(p, clipId, it.clip.fadeOut.lengthFrames, curve) } ?: p
    }
    fun setClipGain(clipId: String, gainDb: Double) = launchEdit { ProjectEditor.setClipGain(it, clipId, gainDb) }
    fun resetFades(clipId: String) = launchEdit { ProjectEditor.resetFades(it, clipId) }

    fun duplicateClip(clipId: String) {
        val id = UUID.randomUUID().toString()
        launchEdit { ProjectEditor.duplicateClip(it, clipId, id) }.invokeOnCompletion { _selectedClipId.value = id }
    }

    fun deleteClip(clipId: String) {
        if (_selectedClipId.value == clipId) _selectedClipId.value = null
        launchEdit { ProjectEditor.deleteClip(it, clipId) }
    }

    /**
     * FR-E10b: cuts the selected clip at the playhead; with no clip selected, cuts every clip
     * under the playhead on the selected track.
     */
    fun splitAtCursor() {
        val frame = playback.cursorFrame
        val selectedClip = _selectedClipId.value
        val trackId = _selectedTrackId.value
        launchEdit { p ->
            val targets = if (selectedClip != null) {
                listOfNotNull(ProjectEditor.findClip(p, selectedClip)?.clip)
            } else {
                p.tracks.firstOrNull { it.id == trackId }?.clips.orEmpty()
            }.filter { ProjectEditor.canSplit(it, frame) }
            targets.fold(p) { acc, clip -> ProjectEditor.splitClip(acc, clip.id, frame, UUID.randomUUID().toString()) }
        }
    }

    /** True if [splitAtCursor] would cut something now. */
    fun canSplitAtCursor(project: Project, cursor: Long): Boolean {
        val selectedClip = _selectedClipId.value
        val clips = if (selectedClip != null) {
            listOfNotNull(ProjectEditor.findClip(project, selectedClip)?.clip)
        } else {
            project.tracks.firstOrNull { it.id == _selectedTrackId.value }?.clips.orEmpty()
        }
        return clips.any { ProjectEditor.canSplit(it, cursor) }
    }

    // --- Transport ----------------------------------------------------------------------------

    fun togglePlay() = playback.togglePlay()
    fun stop() = playback.stop()
    fun toStart() = playback.seek(0)
    fun seek(frame: Long) = playback.seek(frame)

    /** The app left the screen: stop playback, free the audio device and save now. */
    fun onBackground() {
        playback.onBackground()
        viewModelScope.launch { flushSave() }
    }

    // --- Import -------------------------------------------------------------------------------

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val p = _project.filterNotNull().first()
            val trackId = _selectedTrackId.value ?: p.tracks.first().id
            imports.enqueue(uris, trackId, playback.cursorFrame)
        }
    }

    fun cancelImport(jobId: String) = imports.cancel(jobId)

    // --- Project state ------------------------------------------------------------------------

    private fun launchEdit(transform: (Project) -> Project): Job = viewModelScope.launch { edit(transform) }

    /** Applies an edit at once (UI and engine) and saves it shortly after (FR-P4: within 2 s). */
    private suspend fun edit(transform: (Project) -> Project) {
        editLock.withLock {
            val current = _project.value ?: return
            val changed = transform(current)
            if (changed == current) return
            setProject(changed.copy(updatedAt = Instant.now().toString()))
            scheduleSave()
        }
    }

    private fun setProject(project: Project) {
        _project.value = project
        playback.sync(project)
        loadMissingPeaks(project)
    }

    private fun scheduleSave() {
        pendingSave?.cancel()
        pendingSave = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            saveNow()
        }
    }

    private suspend fun flushSave() {
        if (pendingSave?.isActive == true) {
            pendingSave?.cancel()
            saveNow()
        }
    }

    private suspend fun saveNow() = withContext(NonCancellable + Dispatchers.IO) {
        _project.value?.let(store::save)
    }

    override fun onCleared() {
        if (pendingSave?.isActive == true) runBlocking { saveNow() }
        playback.close()
    }

    private fun loadMissingPeaks(project: Project) {
        val missing = project.assets.filter { it.id !in _peaks.value }
        if (missing.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            for (asset in missing) {
                val peaks = runCatching { Peaks.read(store.assetPeaks(project.id, asset.id)) }.getOrNull() ?: continue
                _peaks.update { it + (asset.id to peaks) }
            }
        }
    }

    private fun newProject(): Project {
        val now = Instant.now().toString()
        return Project(
            id = UUID.randomUUID().toString(),
            name = getApplication<Application>().getString(R.string.default_project_name, 1),
            createdAt = now,
            updatedAt = now,
            tracks = listOf(Track(UUID.randomUUID().toString(), trackName(1))),
        )
    }

    private fun trackName(number: Int) = getApplication<Application>().getString(R.string.track_name, number)

    private companion object {
        const val SAVE_DELAY_MS = 500L
    }
}
