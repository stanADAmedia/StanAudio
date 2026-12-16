package com.stanaudio.app.editor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stanaudio.app.R
import com.stanaudio.app.export.ExportCenter
import com.stanaudio.app.export.ExportRequest
import com.stanaudio.app.export.ExportService
import com.stanaudio.app.importing.ImportManager
import com.stanaudio.app.playback.PlaybackController
import com.stanaudio.app.timeline.TimeRegion
import com.stanaudio.core.model.ExportSettings
import com.stanaudio.core.model.FadeCurve
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.Fragment
import com.stanaudio.core.model.Fragments
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.ProjectSession
import com.stanaudio.core.model.ProjectStore
import com.stanaudio.core.model.RippleMode
import com.stanaudio.core.model.Track
import com.stanaudio.engine.peaks.Peaks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID

/**
 * App state: the project list (TRD 4.1) and the open project with its undo history,
 * playback and imports. Main thread only.
 */
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val store = ProjectStore(File(application.filesDir, "projects"))
    private val editLock = Mutex()
    private var pendingSave: Job? = null
    private var session: ProjectSession? = null

    // --- Project list ---------------------------------------------------------------------

    /** Null until loaded. */
    private val _projects = MutableStateFlow<List<ProjectStore.Summary>?>(null)
    val projects: StateFlow<List<ProjectStore.Summary>?> = _projects.asStateFlow()

    // --- Open project ---------------------------------------------------------------------

    private val _project = MutableStateFlow<Project?>(null)
    val project: StateFlow<Project?> = _project.asStateFlow()

    private val _history = MutableStateFlow(false to false)
    /** (canUndo, canRedo). */
    val history: StateFlow<Pair<Boolean, Boolean>> = _history.asStateFlow()

    private val _selectedTrackId = MutableStateFlow<String?>(null)
    val selectedTrackId: StateFlow<String?> = _selectedTrackId.asStateFlow()

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    /** Region selected with a one-finger drag; not part of the project or its history. */
    private val _region = MutableStateFlow<TimeRegion?>(null)
    val region: StateFlow<TimeRegion?> = _region.asStateFlow()

    /** "Сцепка": what moves along with a dragged or deleted clip. A view setting, not part of the project. */
    private val _rippleMode = MutableStateFlow(RippleMode.CLIP)
    val rippleMode: StateFlow<RippleMode> = _rippleMode.asStateFlow()

    fun setRippleMode(mode: RippleMode) {
        _rippleMode.value = mode
    }

    /** Copied fragment (copy / cut / paste); kept while the app runs, also across projects. */
    private val _clipboard = MutableStateFlow<Fragment?>(null)
    val clipboard: StateFlow<Fragment?> = _clipboard.asStateFlow()

    /** Copies the selected area, or else the selected clip. */
    fun copySelection() {
        val p = _project.value ?: return
        val r = _region.value
        val fragment = when {
            r != null -> Fragments.copyRegion(p, r.trackIds, r.start, r.end)
            else -> _selectedClipId.value?.let { Fragments.copyClip(p, it) }
        } ?: return
        if (!fragment.isEmpty) _clipboard.value = fragment
    }

    /** Copy, then delete what was copied (closing the gap when a ripple mode is on). */
    fun cutSelection() {
        copySelection()
        when {
            _region.value != null -> deleteRegion()
            _selectedClipId.value != null -> deleteClip(_selectedClipId.value!!)
        }
    }

    /**
     * Pastes the clipboard at the playhead, starting on the selected track. In "Track →"/"All →" mode
     * it is inserted (later clips move right). From another project, the audio files come along.
     */
    fun paste() {
        val fragment = _clipboard.value ?: return
        val p = _project.value ?: return
        val cursor = playback.cursorFrame
        val trackIndex = p.tracks.indexOfFirst { it.id == _selectedTrackId.value }.coerceAtLeast(0)
        val ripple = _rippleMode.value
        viewModelScope.launch {
            if (fragment.sourceProjectId != p.id) {
                withContext(Dispatchers.IO) {
                    for (asset in fragment.assets) {
                        if (p.assets.any { it.id == asset.id }) continue
                        copyIfMissing(store.assetWav(fragment.sourceProjectId, asset.id), store.assetWav(p.id, asset.id))
                        copyIfMissing(store.assetPeaks(fragment.sourceProjectId, asset.id), store.assetPeaks(p.id, asset.id))
                    }
                }
            }
            edit { Fragments.paste(it, fragment, trackIndex, cursor, ripple) { UUID.randomUUID().toString() } }
            _missingAssets.value = emptySet() // re-check: pasted assets may have brought their files
            _project.value?.let(::loadMissingPeaks)
        }
    }

    private fun copyIfMissing(from: File, to: File) {
        if (to.exists() || !from.isFile) return
        to.parentFile?.mkdirs()
        try {
            from.copyTo(to)
        } catch (e: java.io.IOException) {
            // The clip will show as "missing audio"; nothing else to do.
        }
    }

    /** Magnetic snapping on/off (FR-E4); a view setting, not part of the project. */
    private val _snapEnabled = MutableStateFlow(true)
    val snapEnabled: StateFlow<Boolean> = _snapEnabled.asStateFlow()

    private val _peaks = MutableStateFlow<Map<String, Peaks>>(emptyMap())
    val peaks: StateFlow<Map<String, Peaks>> = _peaks.asStateFlow()

    /** Assets whose audio file is gone; their clips are shown greyed out and stay silent (TRD 10). */
    private val _missingAssets = MutableStateFlow<Set<String>>(emptySet())
    val missingAssets: StateFlow<Set<String>> = _missingAssets.asStateFlow()

    val playback = PlaybackController(application, store, viewModelScope)

    val imports = ImportManager(
        context = application,
        store = store,
        scope = viewModelScope,
        currentProject = { _project.value },
        updateProject = { transform -> edit(transform = transform) },
    )

    init {
        refreshProjects()
    }

    // --- Projects (FR-P1 … FR-P3) ---------------------------------------------------------

    fun refreshProjects() {
        viewModelScope.launch {
            _projects.value = withContext(Dispatchers.IO) { store.list() }
        }
    }

    /** "Project N" with the smallest N not used yet. */
    fun nextProjectName(): String {
        val names = _projects.value.orEmpty().map { it.name }.toSet()
        var n = 1
        while (string(R.string.default_project_name, n) in names) n++
        return string(R.string.default_project_name, n)
    }

    fun createProject(name: String) {
        viewModelScope.launch { create(name) }
    }

    private suspend fun create(name: String) {
        val now = Instant.now().toString()
        val project = Project(
            id = UUID.randomUUID().toString(),
            name = name.trim().take(ProjectEditor.MAX_NAME_LENGTH).ifBlank { nextProjectName() },
            createdAt = now,
            updatedAt = now,
            tracks = listOf(Track(UUID.randomUUID().toString(), trackName(1))),
        )
        withContext(Dispatchers.IO) { store.save(project) }
        open(project)
        refreshProjects()
    }

    fun openProject(projectId: String) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { store.load(projectId) }.getOrNull() } ?: run {
                refreshProjects()
                return@launch
            }
            open(loaded)
        }
    }

    /** Back to the project list: stops playback and imports, saves. */
    fun closeProject() {
        viewModelScope.launch { close() }
    }

    fun renameProject(projectId: String, name: String) {
        if (_project.value?.id == projectId) {
            launchEdit { ProjectEditor.renameProject(it, name) }
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { store.save(ProjectEditor.renameProject(store.load(projectId), name)) }
            }
            refreshProjects()
        }
    }

    fun duplicateProject(projectId: String) {
        viewModelScope.launch {
            if (_project.value?.id == projectId) flushSave()
            withContext(Dispatchers.IO) {
                runCatching {
                    val source = store.load(projectId)
                    store.duplicate(projectId, UUID.randomUUID().toString(), string(R.string.copy_of, source.name), Instant.now().toString())
                }
            }
            refreshProjects()
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            if (_project.value?.id == projectId) close(save = false)
            withContext(Dispatchers.IO) { store.delete(projectId) }
            refreshProjects()
        }
    }

    private suspend fun open(loaded: Project) {
        if (_project.value != null) close()
        // A fresh history cannot refer to anything removed earlier: drop unused assets and stray files.
        val clean = ProjectEditor.pruneUnusedAssets(loaded)
        withContext(Dispatchers.IO) {
            if (clean != loaded) store.save(clean)
            store.collectGarbage(clean)
        }
        session = ProjectSession(clean)
        _selectedTrackId.value = clean.tracks.firstOrNull()?.id
        _selectedClipId.value = null
        _region.value = null
        _peaks.value = emptyMap()
        _missingAssets.value = emptySet()
        playback.seek(0)
        publish(clean)
    }

    private suspend fun close(save: Boolean = true) {
        imports.cancelAll()
        playback.stop()
        if (save) flushSave() else pendingSave?.cancel()
        session = null
        _project.value = null
        _history.value = false to false
        _selectedClipId.value = null
        _region.value = null
        _peaks.value = emptyMap()
        playback.sync(blank) // unmaps the asset files
        refreshProjects()
    }

    // --- Undo / redo (FR-P5) --------------------------------------------------------------

    fun undo() = launchHistory { it.undo() }
    fun redo() = launchHistory { it.redo() }

    private fun launchHistory(step: (ProjectSession) -> Project?) {
        viewModelScope.launch {
            editLock.withLock {
                val s = session ?: return@withLock
                if (step(s) == null) return@withLock
                val p = s.replaceSilently { it.copy(updatedAt = Instant.now().toString()) }
                if (_selectedClipId.value?.let { ProjectEditor.findClip(p, it) } == null) _selectedClipId.value = null
                publish(p)
                scheduleSave()
            }
        }
    }

    // --- Tracks ---------------------------------------------------------------------------

    fun selectTrack(trackId: String) {
        _selectedTrackId.value = trackId
    }

    fun addTrack() {
        val id = UUID.randomUUID().toString()
        launchEdit { p -> if (ProjectEditor.canAddTrack(p)) ProjectEditor.addTrack(p, id, trackName(p.tracks.size + 1)) else p }
            .invokeOnCompletion { if (_project.value?.tracks?.any { it.id == id } == true) _selectedTrackId.value = id }
    }

    fun renameTrack(trackId: String, name: String) = launchEdit { ProjectEditor.renameTrack(it, trackId, name) }

    fun deleteTrack(trackId: String) {
        launchEdit { p -> if (p.tracks.size > 1) ProjectEditor.deleteTrack(p, trackId) else p }.invokeOnCompletion {
            val p = _project.value ?: return@invokeOnCompletion
            if (p.tracks.none { it.id == _selectedTrackId.value }) _selectedTrackId.value = p.tracks.firstOrNull()?.id
            if (_selectedClipId.value?.let { ProjectEditor.findClip(p, it) } == null) _selectedClipId.value = null
        }
    }

    fun setTrackGain(trackId: String, gainDb: Double) = launchEdit("trackGain:$trackId") { ProjectEditor.setTrackGain(it, trackId, gainDb) }
    fun setTrackPan(trackId: String, pan: Double) = launchEdit("trackPan:$trackId") { ProjectEditor.setTrackPan(it, trackId, pan) }
    fun setTrackMute(trackId: String, mute: Boolean) = launchEdit { ProjectEditor.setTrackMute(it, trackId, mute) }
    fun setTrackSolo(trackId: String, solo: Boolean) = launchEdit { ProjectEditor.setTrackSolo(it, trackId, solo) }
    fun setMasterGain(gainDb: Double) = launchEdit("master") { ProjectEditor.setMasterGain(it, gainDb) }

    // --- Clips (TRD 4.4) ------------------------------------------------------------------

    fun selectRegion(region: TimeRegion?) {
        _region.value = region
        if (region != null) _selectedClipId.value = null
    }

    /** Deletes the audio inside the selected region on its tracks (undoable). */
    fun deleteRegion() {
        val r = _region.value ?: return
        _region.value = null
        val ripple = _rippleMode.value
        launchEdit { ProjectEditor.deleteRange(it, r.trackIds, r.start, r.end, ripple) { UUID.randomUUID().toString() } }
    }

    fun selectClip(clipId: String?) {
        if (clipId != null) _region.value = null
        _selectedClipId.value = clipId
        val p = _project.value ?: return
        if (clipId != null) ProjectEditor.findClip(p, clipId)?.let { _selectedTrackId.value = it.track.id }
    }

    fun setSnapEnabled(enabled: Boolean) {
        _snapEnabled.value = enabled
    }

    fun moveClip(clipId: String, toTrackId: String, startFrame: Long) {
        _selectedTrackId.value = toTrackId
        val ripple = _rippleMode.value
        launchEdit { ProjectEditor.moveClip(it, clipId, toTrackId, startFrame, ripple) }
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
    fun setClipGain(clipId: String, gainDb: Double) = launchEdit("clipGain:$clipId") { ProjectEditor.setClipGain(it, clipId, gainDb) }
    fun resetFades(clipId: String) = launchEdit { ProjectEditor.resetFades(it, clipId) }

    fun duplicateClip(clipId: String) {
        val id = UUID.randomUUID().toString()
        launchEdit { ProjectEditor.duplicateClip(it, clipId, id) }.invokeOnCompletion { _selectedClipId.value = id }
    }

    fun deleteClip(clipId: String) {
        if (_selectedClipId.value == clipId) _selectedClipId.value = null
        val ripple = _rippleMode.value
        launchEdit { ProjectEditor.deleteClip(it, clipId, ripple) }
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

    // --- Export (TRD 4.6) -----------------------------------------------------------------

    val exportState = ExportCenter.state

    /** FR-X2a: the last chosen settings are remembered in the project (not part of undo history). */
    fun setExportSettings(settings: ExportSettings) {
        viewModelScope.launch { applyExportSettings(settings) }
    }

    private suspend fun applyExportSettings(settings: ExportSettings) {
        editLock.withLock {
            val s = session ?: return
            if (s.project.exportSettings == settings) return
            publish(s.replaceSilently { it.copy(exportSettings = settings) })
            scheduleSave()
        }
    }

    /** Saves the project, then renders it in the foreground export service. */
    fun startExport(settings: ExportSettings, destination: Uri?) {
        viewModelScope.launch {
            applyExportSettings(settings)
            pendingSave?.cancel()
            saveNow()
            val p = _project.value ?: return@launch
            playback.pause()
            ExportService.start(getApplication(), ExportRequest(p.id, settings, destination))
        }
    }

    fun cancelExport() = ExportService.cancel(getApplication())
    fun dismissExport() = ExportCenter.dismiss()

    // --- Transport ------------------------------------------------------------------------

    fun togglePlay() = playback.togglePlay()
    fun stop() = playback.stop()
    fun toStart() = playback.seek(0)
    fun seek(frame: Long) = playback.seek(frame)

    /** The app left the screen: stop playback, free the audio device and save now. */
    fun onBackground() {
        playback.onBackground()
        viewModelScope.launch { flushSave() }
    }

    // --- Import ---------------------------------------------------------------------------

    /** Imports into the open project; from the list (e.g. "Share"), opens the latest project first. */
    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            if (_project.value == null) {
                val latest = withContext(Dispatchers.IO) { store.mostRecent() }
                if (latest != null) open(latest) else create(nextProjectName())
            }
            val p = _project.value ?: return@launch
            val trackId = _selectedTrackId.value ?: p.tracks.first().id
            imports.enqueue(uris, trackId, playback.cursorFrame)
        }
    }

    fun cancelImport(jobId: String) = imports.cancel(jobId)

    // --- Project state --------------------------------------------------------------------

    private fun launchEdit(coalesceKey: String? = null, transform: (Project) -> Project): Job =
        viewModelScope.launch { edit(coalesceKey, transform) }

    /** Applies an edit at once (UI and engine), records it for undo and saves shortly after (FR-P4). */
    private suspend fun edit(coalesceKey: String? = null, transform: (Project) -> Project) {
        editLock.withLock {
            val s = session ?: return
            val changed = runCatching { s.edit(coalesceKey) { transform(it) } }.getOrNull() ?: return
            val stamped = s.replaceSilently { changed.copy(updatedAt = Instant.now().toString()) }
            publish(stamped)
            scheduleSave()
        }
    }

    private fun publish(project: Project) {
        _project.value = project
        _history.value = (session?.canUndo ?: false) to (session?.canRedo ?: false)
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
        val todo = project.assets.filter { it.id !in _peaks.value && it.id !in _missingAssets.value }
        if (todo.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            for (asset in todo) {
                if (!store.assetWav(project.id, asset.id).isFile) {
                    _missingAssets.update { it + asset.id }
                    continue
                }
                val peaks = runCatching { Peaks.read(store.assetPeaks(project.id, asset.id)) }.getOrNull() ?: continue
                _peaks.update { it + (asset.id to peaks) }
            }
        }
    }

    private fun string(id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)
    private fun trackName(number: Int) = string(R.string.track_name, number)

    private companion object {
        const val SAVE_DELAY_MS = 500L
        val blank = Project(id = "", name = "", createdAt = "", updatedAt = "")
    }
}
