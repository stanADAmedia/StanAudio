package com.stanaudio.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import com.stanaudio.app.editor.EditorActions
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
            val peaks by viewModel.peaks.collectAsStateWithLifecycle()
            val jobs by viewModel.imports.jobs.collectAsStateWithLifecycle()
            val transport by viewModel.playback.state.collectAsStateWithLifecycle()
            val meters by viewModel.playback.meters.collectAsStateWithLifecycle()
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                viewModel.importUris(uris)
            }
            val actions = remember(picker) {
                object : EditorActions {
                    override fun import() = picker.launch(AUDIO_MIME_TYPES)
                    override fun addTrack() = viewModel.addTrack()
                    override fun selectTrack(trackId: String) = viewModel.selectTrack(trackId)
                    override fun cancelImport(jobId: String) = viewModel.cancelImport(jobId)
                    override fun setTrackGain(trackId: String, gainDb: Double) { viewModel.setTrackGain(trackId, gainDb) }
                    override fun setTrackPan(trackId: String, pan: Double) { viewModel.setTrackPan(trackId, pan) }
                    override fun setTrackMute(trackId: String, mute: Boolean) { viewModel.setTrackMute(trackId, mute) }
                    override fun setTrackSolo(trackId: String, solo: Boolean) { viewModel.setTrackSolo(trackId, solo) }
                    override fun setMasterGain(gainDb: Double) { viewModel.setMasterGain(gainDb) }
                    override fun togglePlay() = viewModel.togglePlay()
                    override fun stop() = viewModel.stop()
                    override fun toStart() = viewModel.toStart()
                    override fun seek(frame: Long) = viewModel.seek(frame)
                }
            }
            StanAudioTheme {
                EditorScreen(
                    project = project,
                    selectedTrackId = selectedTrack,
                    peaks = peaks,
                    jobs = jobs,
                    transport = transport,
                    meters = meters,
                    layout = editorLayoutFor(windowSize.widthSizeClass),
                    actions = actions,
                )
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
