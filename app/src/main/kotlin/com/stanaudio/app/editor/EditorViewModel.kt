package com.stanaudio.app.editor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stanaudio.app.R
import com.stanaudio.app.importing.ImportManager
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.ProjectStore
import com.stanaudio.core.model.Track
import com.stanaudio.engine.peaks.Peaks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID

/** Holds the open project and runs imports into it. Project list/management arrives in M4. */
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val store = ProjectStore(File(application.filesDir, "projects"))
    private val saveLock = Mutex()

    private val _project = MutableStateFlow<Project?>(null)
    val project: StateFlow<Project?> = _project.asStateFlow()

    private val _selectedTrackId = MutableStateFlow<String?>(null)
    val selectedTrackId: StateFlow<String?> = _selectedTrackId.asStateFlow()

    /** Playhead position in frames. The timeline that moves it arrives in M3. */
    private val cursorFrame = MutableStateFlow(0L)

    private val _peaks = MutableStateFlow<Map<String, Peaks>>(emptyMap())
    val peaks: StateFlow<Map<String, Peaks>> = _peaks.asStateFlow()

    val imports = ImportManager(
        context = application,
        store = store,
        scope = viewModelScope,
        currentProject = { _project.value },
        updateProject = ::updateProject,
    )

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { store.mostRecent() ?: newProject().also(store::save) }
            _project.value = loaded
            _selectedTrackId.value = loaded.tracks.firstOrNull()?.id
            loadMissingPeaks(loaded)
        }
    }

    fun selectTrack(trackId: String) {
        _selectedTrackId.value = trackId
    }

    fun addTrack() {
        val id = UUID.randomUUID().toString()
        viewModelScope.launch {
            updateProject { p ->
                if (ProjectEditor.canAddTrack(p)) ProjectEditor.addTrack(p, id, trackName(p.tracks.size + 1)) else p
            }
            if (_project.value?.tracks?.any { it.id == id } == true) _selectedTrackId.value = id
        }
    }

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val p = _project.filterNotNull().first()
            val trackId = _selectedTrackId.value ?: p.tracks.first().id
            imports.enqueue(uris, trackId, cursorFrame.value)
        }
    }

    fun cancelImport(jobId: String) = imports.cancel(jobId)

    private suspend fun updateProject(transform: (Project) -> Project) {
        saveLock.withLock {
            val current = _project.value ?: return
            val changed = transform(current)
            if (changed == current) return
            val stamped = changed.copy(updatedAt = Instant.now().toString())
            withContext(Dispatchers.IO) { store.save(stamped) }
            _project.value = stamped
            loadMissingPeaks(stamped)
        }
    }

    private fun loadMissingPeaks(project: Project) {
        val missing = project.assets.filter { it.id !in _peaks.value }
        if (missing.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            for (asset in missing) {
                val file = store.assetPeaks(project.id, asset.id)
                val peaks = runCatching { Peaks.read(file) }.getOrNull() ?: continue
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
}
