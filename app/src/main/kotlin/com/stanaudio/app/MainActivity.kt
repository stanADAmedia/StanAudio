package com.stanaudio.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stanaudio.app.editor.EditorUiState
import com.stanaudio.app.editor.ViewModelEditorActions
import com.stanaudio.app.projects.ProjectListActions
import com.stanaudio.app.projects.ProjectListScreen
import com.stanaudio.app.editor.EditorScreen
import com.stanaudio.app.editor.EditorViewModel
import com.stanaudio.app.ui.editorLayoutFor
import com.stanaudio.app.ui.theme.StanAudioTheme

class MainActivity : ComponentActivity() {

    private val viewModel: EditorViewModel by viewModels()

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleShareIntent(intent)
        setContent {
            val windowSize = calculateWindowSizeClass(this)
            val project by viewModel.project.collectAsStateWithLifecycle()
            val selectedTrack by viewModel.selectedTrackId.collectAsStateWithLifecycle()
            val selectedClip by viewModel.selectedClipId.collectAsStateWithLifecycle()
            val snap by viewModel.snapEnabled.collectAsStateWithLifecycle()
            val peaks by viewModel.peaks.collectAsStateWithLifecycle()
            val jobs by viewModel.imports.jobs.collectAsStateWithLifecycle()
            val transport by viewModel.playback.state.collectAsStateWithLifecycle()
            val meters by viewModel.playback.meters.collectAsStateWithLifecycle()
            val projects by viewModel.projects.collectAsStateWithLifecycle()
            val history by viewModel.history.collectAsStateWithLifecycle()
            val missing by viewModel.missingAssets.collectAsStateWithLifecycle()
            val region by viewModel.region.collectAsStateWithLifecycle()
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                viewModel.importUris(uris)
            }
            val actions = remember(picker) { ViewModelEditorActions(viewModel) { picker.launch(AUDIO_MIME_TYPES) } }
            val state = EditorUiState(
                project = project,
                selectedTrackId = selectedTrack,
                selectedClipId = selectedClip,
                snapEnabled = snap,
                canSplit = project?.let { viewModel.canSplitAtCursor(it, transport.positionFrames) } ?: false,
                peaks = peaks,
                jobs = jobs,
                transport = transport,
                meters = meters,
                canUndo = history.first,
                canRedo = history.second,
                missingAssetIds = missing,
                region = region,
            )
            val listActions = remember {
                object : ProjectListActions {
                    override fun open(projectId: String) = viewModel.openProject(projectId)
                    override fun create(name: String) = viewModel.createProject(name)
                    override fun rename(projectId: String, name: String) = viewModel.renameProject(projectId, name)
                    override fun duplicate(projectId: String) = viewModel.duplicateProject(projectId)
                    override fun delete(projectId: String) = viewModel.deleteProject(projectId)
                }
            }
            StanAudioTheme {
                if (project != null) {
                    BackHandler { viewModel.closeProject() }
                    EditorScreen(state, editorLayoutFor(windowSize.widthSizeClass), actions)
                } else {
                    ProjectListScreen(projects, viewModel::nextProjectName, listActions)
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // No background playback in the MVP: stop and release the audio device (unless just rotating).
        if (!isChangingConfigurations) viewModel.onBackground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    /** "Share" and "Open with" from other apps (FR-I3). */
    private fun handleShareIntent(intent: Intent?) {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        viewModel.importUris(uris)
    }

    private companion object {
        val AUDIO_MIME_TYPES = arrayOf("audio/*")
    }
}
