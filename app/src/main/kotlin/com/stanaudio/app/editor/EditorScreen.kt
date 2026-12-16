package com.stanaudio.app.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.export.ExportDialog
import com.stanaudio.app.export.ExportSpec
import com.stanaudio.app.export.ExportState
import com.stanaudio.app.export.ExportStatus
import com.stanaudio.app.importing.ImportManager.ImportJob
import com.stanaudio.app.importing.ImportManager.Phase
import com.stanaudio.app.playback.PlaybackController
import com.stanaudio.app.timeline.Timeline
import com.stanaudio.app.timeline.TimelineController
import com.stanaudio.app.timeline.TimeRegion
import com.stanaudio.app.ui.EditorLayout
import com.stanaudio.app.ui.theme.Stan
import com.stanaudio.app.ui.NameDialog
import com.stanaudio.app.ui.TransportIcons
import com.stanaudio.app.ui.formatTime
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.ProjectLimits
import com.stanaudio.core.model.RippleMode
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.PaddingValues
import com.stanaudio.engine.importing.ImportError
import com.stanaudio.engine.peaks.Peaks
import com.stanaudio.engine.playback.PlaybackEngine

/** Everything the editor screen shows. */
data class EditorUiState(
    val project: Project?,
    val selectedTrackId: String?,
    val selectedClipId: String?,
    val snapEnabled: Boolean,
    val canSplit: Boolean,
    val peaks: Map<String, Peaks>,
    val jobs: List<ImportJob>,
    val transport: PlaybackController.State,
    val meters: FloatArray,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val missingAssetIds: Set<String> = emptySet(),
    val region: TimeRegion? = null,
    val export: ExportState = ExportState.Idle,
    val rippleMode: RippleMode = RippleMode.CLIP,
    val canPaste: Boolean = false,
)

private val RulerHeight = 28.dp
private val MinLane = 48.dp
private val MaxLane = 140.dp

/**
 * The editor (TRD 7.1/7.2) in three layouts chosen by window width:
 *  - COMPACT (phone, portrait): top bar, timeline, clip panel or master below, transport at the bottom;
 *    track volume/pan open in a sheet.
 *  - MEDIUM (phone, landscape): one row of transport and buttons on top to leave height for the lanes;
 *    clip panel on the right.
 *  - EXPANDED (tablet): full track headers, permanent clip/master panel on the right.
 */
@Composable
fun EditorScreen(state: EditorUiState, layout: EditorLayout, actions: EditorActions) {
    val project = state.project
    if (project == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val timeline = remember { TimelineController() }
    var sheetTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    sheetTrackId?.let { id ->
        project.tracks.firstOrNull { it.id == id }?.let {
            TrackSheet(it, canDelete = project.tracks.size > 1, actions = actions) { sheetTrackId = null }
        } ?: run { sheetTrackId = null }
    }
    if (renaming) {
        NameDialog(
            stringResource(R.string.action_rename), project.name, stringResource(R.string.action_save),
            onConfirm = { actions.renameProject(it); renaming = false }, onDismiss = { renaming = false },
        )
    }
    val onRename = { renaming = true }
    var exporting by rememberSaveable { mutableStateOf(false) }
    if (exporting) {
        ExportDialog(
            settings = project.exportSettings,
            projectName = project.name,
            onChange = actions::setExportSettings,
            onExport = { exporting = false; actions.export(project.exportSettings) },
            onSaveAs = { exporting = false; actions.exportAs(project.exportSettings, ExportSpec.fileName(project.name, project.exportSettings)) },
            onDismiss = { exporting = false },
        )
    }
    val canExport = ProjectEditor.lengthFrames(project) > 0 && state.export !is ExportState.Running
    val onExport = { exporting = true }
    @Composable
    fun Status(modifier: Modifier) = ExportStatus(
        state.export, actions::cancelExport, actions::openExported, actions::shareExported, actions::dismissExport, modifier,
    )
    val selectedClip = state.selectedClipId?.let { ProjectEditor.findClip(project, it)?.clip }
    val clipName = selectedClip?.let { c -> project.assets.firstOrNull { it.id == c.assetId }?.originalName }.orEmpty()

    @Composable
    fun Workspace(modifier: Modifier) = TimelineWorkspace(state, project, layout, timeline, actions, modifier) { sheetTrackId = it }

    when (layout) {
        EditorLayout.COMPACT -> Scaffold(
            containerColor = Stan.colors.canvas,
            topBar = { CompactTopBar(project.name, state, actions, onRename, canExport, onExport) },
            bottomBar = { TransportBar(state, project, actions, Modifier.navigationBarsPadding()) },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                EditToolbar(state, actions)
                HorizontalDivider(color = Stan.colors.hairline)
                Workspace(Modifier.weight(1f))
                Status(Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                if (state.region != null || selectedClip != null) {
                    HorizontalDivider(color = Stan.colors.hairline)
                    Surface(color = Stan.colors.card) {
                        if (state.region != null) {
                            RegionPanel(state.region, actions, Modifier.fillMaxWidth())
                        } else if (selectedClip != null) {
                            ClipPanel(selectedClip, clipName, state.canSplit, compact = true, actions = actions)
                        }
                    }
                }
                ImportJobs(state.jobs, actions, Modifier.padding(horizontal = 8.dp))
                OutputError(state.transport)
                HorizontalDivider(color = Stan.colors.hairline)
                MasterStrip(project.masterGainDb, state.meters.getOrElse(PlaybackEngine.MASTER) { 0f }, actions)
            }
        }
        EditorLayout.MEDIUM, EditorLayout.EXPANDED -> Surface(Modifier.fillMaxSize(), color = Stan.colors.canvas) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                TransportBar(state, project, actions, Modifier, showTitle = true, onRename = onRename, canExport = canExport, onExport = onExport)
                HorizontalDivider(color = Stan.colors.hairline)
                EditToolbar(state, actions)
                HorizontalDivider(color = Stan.colors.hairline)
                Workspace(Modifier.weight(1f))
                // Everything that used to be in the side panel, laid out horizontally along the bottom.
                val hasPanel = state.region != null || selectedClip != null
                if (hasPanel || state.jobs.isNotEmpty() || state.export !is ExportState.Idle || state.transport.outputError) {
                    HorizontalDivider(color = Stan.colors.hairline)
                    Surface(color = Stan.colors.card) {
                        Column(Modifier.fillMaxWidth()) {
                            Status(Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            when {
                                state.region != null -> RegionPanel(state.region, actions, Modifier.fillMaxWidth(), horizontal = true)
                                selectedClip != null -> ClipPanel(selectedClip, clipName, state.canSplit, compact = false, actions = actions, horizontal = true)
                            }
                            ImportJobs(state.jobs, actions, Modifier.padding(horizontal = 8.dp))
                            OutputError(state.transport)
                        }
                    }
                }
                HorizontalDivider(color = Stan.colors.hairline)
                MasterStrip(project.masterGainDb, state.meters.getOrElse(PlaybackEngine.MASTER) { 0f }, actions)
            }
        }
    }
}

/**
 * Editing tools in one row: magnet (snapping), "сцепка" (what moves along with a clip) and import.
 */
@Composable
private fun EditToolbar(state: EditorUiState, actions: EditorActions) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Stan.colors.canvas)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SnapToggle(state.snapEnabled, actions)
        Text(stringResource(R.string.ripple_label), style = MaterialTheme.typography.labelMedium, color = Stan.colors.muted)
        RippleMode.entries.forEach { mode ->
            PillToggle(
                text = stringResource(
                    when (mode) {
                        RippleMode.CLIP -> R.string.ripple_clip
                        RippleMode.TRACK -> R.string.ripple_track
                        RippleMode.ALL -> R.string.ripple_all
                    },
                ),
                checked = state.rippleMode == mode,
                onClick = { actions.setRippleMode(mode) },
                height = 32.dp,
                role = androidx.compose.ui.semantics.Role.RadioButton,
                description = stringResource(
                    when (mode) {
                        RippleMode.CLIP -> R.string.ripple_clip_description
                        RippleMode.TRACK -> R.string.ripple_track_description
                        RippleMode.ALL -> R.string.ripple_all_description
                    },
                ),
            )
        }
        Spacer(Modifier.width(8.dp))
        GhostButton(stringResource(R.string.action_paste), actions::paste, enabled = state.canPaste)
        GhostButton(stringResource(R.string.action_import), actions::import)
    }
}

/** Track headers + timeline, with lanes sized to fit all tracks (5 lanes fit without scrolling). */
@Composable
private fun TimelineWorkspace(
    state: EditorUiState,
    project: Project,
    layout: EditorLayout,
    controller: TimelineController,
    actions: EditorActions,
    modifier: Modifier,
    onOpenTrack: (String) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val lanes = project.tracks.size.coerceAtLeast(1)
        // Lanes share the height; when even the minimum does not fit, they scroll vertically.
        val laneHeight: Dp = ((maxHeight - RulerHeight) / lanes).coerceIn(MinLane, MaxLane)
        val laneScroll = rememberScrollState()
        Row(Modifier.fillMaxSize()) {
            TrackHeaders(
                project.tracks, layout, state.selectedTrackId, state.meters, RulerHeight, laneHeight, laneScroll, actions, onOpenTrack,
            )
            Timeline(
                project = project,
                peaks = state.peaks,
                playhead = state.transport.positionFrames,
                playing = state.transport.playing,
                selectedTrackId = state.selectedTrackId,
                selectedClipId = state.selectedClipId,
                region = state.region,
                snapEnabled = state.snapEnabled,
                missingAssetIds = state.missingAssetIds,
                rippleMode = state.rippleMode,
                laneHeight = laneHeight,
                rulerHeight = RulerHeight,
                laneScroll = laneScroll,
                actions = actions,
                description = stringResource(R.string.timeline_description, project.tracks.size, project.tracks.sumOf { it.clips.size }),
                modifier = Modifier.weight(1f).fillMaxHeight(),
                controller = controller,
                accessibilityActions = timelineAccessibilityActions(project, state, actions),
            )
        }
        if (project.assets.isEmpty() && state.jobs.isEmpty()) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.empty_project_hint), style = MaterialTheme.typography.bodyLarge)
                ActionButton(stringResource(R.string.action_import), actions::import)
            }
        }
    }
}

/**
 * TalkBack actions for the timeline (TRD 7.3): everything the gestures do, as a list —
 * pick a clip, nudge it by a second, move it to the track above/below, move the playhead.
 */
@Composable
private fun timelineAccessibilityActions(project: Project, state: EditorUiState, actions: EditorActions): List<CustomAccessibilityAction> {
    val result = mutableListOf<CustomAccessibilityAction>()
    val second = project.sampleRate.toLong()
    val playhead = state.transport.positionFrames
    result += CustomAccessibilityAction(stringResource(R.string.a11y_playhead_back)) { actions.seek((playhead - second).coerceAtLeast(0)); true }
    result += CustomAccessibilityAction(stringResource(R.string.a11y_playhead_forward)) { actions.seek(playhead + second); true }
    val selected = state.selectedClipId?.let { ProjectEditor.findClip(project, it) }
    if (selected != null) {
        val c = selected.clip
        val trackId = selected.track.id
        result += CustomAccessibilityAction(stringResource(R.string.a11y_clip_earlier)) {
            actions.moveClip(c.id, trackId, (c.startFrame - second).coerceAtLeast(0)); true
        }
        result += CustomAccessibilityAction(stringResource(R.string.a11y_clip_later)) {
            actions.moveClip(c.id, trackId, c.startFrame + second); true
        }
        project.tracks.getOrNull(selected.trackIndex - 1)?.let { up ->
            result += CustomAccessibilityAction(stringResource(R.string.a11y_clip_to_track, up.name)) {
                actions.moveClip(c.id, up.id, c.startFrame); true
            }
        }
        project.tracks.getOrNull(selected.trackIndex + 1)?.let { down ->
            result += CustomAccessibilityAction(stringResource(R.string.a11y_clip_to_track, down.name)) {
                actions.moveClip(c.id, down.id, c.startFrame); true
            }
        }
        result += CustomAccessibilityAction(stringResource(R.string.a11y_clip_to_playhead)) {
            actions.moveClip(c.id, trackId, playhead); true
        }
    }
    for (track in project.tracks) {
        for (clip in track.clips) {
            if (clip.id == state.selectedClipId) continue
            val name = project.assets.firstOrNull { it.id == clip.assetId }?.originalName.orEmpty()
            result += CustomAccessibilityAction(
                stringResource(R.string.a11y_select_clip, name, track.name, formatTime(clip.startFrame)),
            ) { actions.selectClip(clip.id); true }
        }
    }
    return result
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactTopBar(
    title: String,
    state: EditorUiState,
    actions: EditorActions,
    onRename: () -> Unit,
    canExport: Boolean,
    onExport: () -> Unit,
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Stan.colors.canvas),
        navigationIcon = { BackButton(actions) },
        title = { ProjectTitle(title, onRename) },
        actions = {
            UndoRedo(state, actions)
            ExportButton(canExport, onExport, Modifier.padding(end = 8.dp))
        },
    )
}

@Composable
private fun BackButton(actions: EditorActions) {
    IconButton(onClick = actions::back) { Icon(TransportIcons.Back, stringResource(R.string.action_back)) }
}

/** Project name; tap to rename (FR-P3). */
@Composable
private fun ProjectTitle(title: String, onRename: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.clickable(onClickLabel = stringResource(R.string.action_rename), onClick = onRename),
    )
}

/** Mixdown to a WAV/MP3 file (TRD 4.6): a labelled button, so it is easy to find. */
@Composable
private fun ExportButton(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(40.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Stan.colors.action, contentColor = Stan.colors.onAction),
        contentPadding = PaddingValues(horizontal = 14.dp),
    ) {
        Icon(TransportIcons.Export, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.action_export), style = MaterialTheme.typography.labelLarge)
    }
}

/** Undo / redo (FR-P5). */
@Composable
private fun UndoRedo(state: EditorUiState, actions: EditorActions) {
    IconButton(onClick = actions::undo, enabled = state.canUndo) { Icon(TransportIcons.Undo, stringResource(R.string.action_undo)) }
    IconButton(onClick = actions::redo, enabled = state.canRedo) { Icon(TransportIcons.Redo, stringResource(R.string.action_redo)) }
}

@Composable
private fun SnapToggle(enabled: Boolean, actions: EditorActions) {
    IconToggleButton(checked = enabled, onCheckedChange = actions::setSnapEnabled) {
        Icon(
            TransportIcons.Magnet,
            stringResource(R.string.action_snap),
            tint = if (enabled) Stan.colors.ink else Stan.colors.muted.copy(alpha = 0.6f),
        )
    }
}

/**
 * Transport and editing buttons (TRD 7.1): to start, play/pause, stop, split, add track, time.
 * With [showTitle] (wide layouts) it also carries the project name, snap and import.
 */
@Composable
private fun TransportBar(
    state: EditorUiState,
    project: Project,
    actions: EditorActions,
    modifier: Modifier,
    showTitle: Boolean = false,
    onRename: () -> Unit = {},
    canExport: Boolean = false,
    onExport: () -> Unit = {},
) {
    val transport = state.transport
    Surface(color = Stan.colors.canvas, modifier = modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (showTitle) {
                BackButton(actions)
                ProjectTitle(project.name, onRename, Modifier.width(140.dp))
                UndoRedo(state, actions)
            }
            IconButton(onClick = actions::toStart) { Icon(TransportIcons.ToStart, stringResource(R.string.action_to_start)) }
            FilledIconButton(
                onClick = actions::togglePlay,
                modifier = Modifier.size(52.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Stan.colors.action, contentColor = Stan.colors.onAction),
            ) {
                Icon(
                    if (transport.playing) TransportIcons.Pause else TransportIcons.Play,
                    stringResource(if (transport.playing) R.string.action_pause else R.string.action_play),
                )
            }
            IconButton(onClick = actions::stop) { Icon(TransportIcons.Stop, stringResource(R.string.action_stop)) }
            IconButton(onClick = actions::splitAtCursor, enabled = state.canSplit) {
                Icon(TransportIcons.Scissors, stringResource(R.string.action_split))
            }
            IconButton(onClick = actions::addTrack, enabled = ProjectEditor.canAddTrack(project)) {
                Icon(TransportIcons.Plus, stringResource(R.string.action_add_track, project.tracks.size, ProjectLimits.MAX_TRACKS))
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (showTitle) "${formatTime(transport.positionFrames)} / ${formatTime(transport.lengthFrames)}" else formatTime(transport.positionFrames),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            )
            if (showTitle) {
                Spacer(Modifier.width(8.dp))
                ExportButton(canExport, onExport)
            }
        }
    }
}

/** Master volume and level in one row along the bottom (always visible). */
@Composable
private fun MasterStrip(gainDb: Double, meter: Float, actions: EditorActions) {
    Row(
        Modifier.fillMaxWidth().background(Stan.colors.card).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.master), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.width(12.dp))
        GainSlider(gainDb, stringResource(R.string.master_volume), actions::setMasterGain, Modifier.weight(1f))
        LevelMeter(meter, Modifier.width(64.dp).height(6.dp))
    }
}

@Composable
private fun ImportJobs(jobs: List<ImportJob>, actions: EditorActions, modifier: Modifier = Modifier) {
    if (jobs.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        jobs.forEach { job -> ImportJobRow(job) { actions.cancelImport(job.id) } }
    }
}

@Composable
private fun OutputError(transport: PlaybackController.State) {
    if (transport.outputError) {
        Text(stringResource(R.string.playback_error), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun ImportJobRow(job: ImportJob, onCancel: () -> Unit) {
    Surface(shape = RoundedCornerShape(4.dp), color = Stan.colors.card) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(job.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                when (job.phase) {
                    Phase.FAILED -> Text(
                        stringResource(job.error.messageRes()),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Phase.QUEUED -> Text(stringResource(R.string.import_queued), style = MaterialTheme.typography.bodySmall)
                    else -> {
                        val progress = job.progress
                        if (progress == null) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            TextButton(onClick = onCancel) {
                Text(stringResource(if (job.phase == Phase.FAILED) R.string.action_dismiss else R.string.action_cancel))
            }
        }
    }
}

private fun ImportError?.messageRes(): Int = when (this) {
    ImportError.UNSUPPORTED_FORMAT -> R.string.import_error_unsupported
    ImportError.CORRUPT -> R.string.import_error_corrupt
    ImportError.TOO_LONG -> R.string.import_error_too_long
    ImportError.NOT_ENOUGH_SPACE -> R.string.import_error_space
    ImportError.IO, null -> R.string.import_error_io
}

