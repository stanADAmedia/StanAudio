package com.stanaudio.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.stanaudio.core.model.ExportSettings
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
            val ripple by viewModel.rippleMode.collectAsStateWithLifecycle()
            val clipboard by viewModel.clipboard.collectAsStateWithLifecycle()
            val export by viewModel.exportState.collectAsStateWithLifecycle()
            var pendingExport by remember { mutableStateOf<ExportSettings?>(null) }
            val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                // Export either way: without notifications it still runs; without storage access it explains.
                pendingExport?.let { viewModel.startExport(it, null) }
                pendingExport = null
            }
            val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
                val settings = pendingExport
                pendingExport = null
                if (uri != null && settings != null) viewModel.startExport(settings, uri)
            }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                viewModel.importUris(uris)
            }
            val actions = remember(picker, permissions, saveAs) {
                ViewModelEditorActions(
                    vm = viewModel,
                    onImport = { picker.launch(AUDIO_MIME_TYPES) },
                    onExport = { settings ->
                        val needed = exportPermissions().filter {
                            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
                        }
                        if (needed.isEmpty()) {
                            viewModel.startExport(settings, null)
                        } else {
                            pendingExport = settings
                            permissions.launch(needed.toTypedArray())
                        }
                    },
                    onExportAs = { settings, fileName ->
                        pendingExport = settings
                        saveAs.launch(fileName)
                    },
                    onOpen = { done ->
                        launchSafely(
                            Intent(Intent.ACTION_VIEW).setDataAndType(done.uri, done.mimeType)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        )
                    },
                    onShare = { done ->
                        launchSafely(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType(done.mimeType).putExtra(Intent.EXTRA_STREAM, done.uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                null,
                            ),
                        )
                    },
                )
            }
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
                export = export,
                rippleMode = ripple,
                canPaste = clipboard != null,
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

    /** POST_NOTIFICATIONS (Android 13+) for the progress notification; storage on Android 8–9. */
    private fun exportPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    private fun launchSafely(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // No app can open this file type; nothing else to do.
        }
    }

    private companion object {
        val AUDIO_MIME_TYPES = arrayOf("audio/*")
    }
}
