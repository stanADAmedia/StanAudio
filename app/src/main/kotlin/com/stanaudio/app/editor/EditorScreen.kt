package com.stanaudio.app.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.importing.ImportManager.ImportJob
import com.stanaudio.app.importing.ImportManager.Phase
import com.stanaudio.app.playback.PlaybackController
import com.stanaudio.app.ui.EditorLayout
import com.stanaudio.app.ui.Fader
import com.stanaudio.app.ui.TransportIcons
import com.stanaudio.app.ui.formatTime
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.ProjectLimits
import com.stanaudio.core.model.Track
import com.stanaudio.engine.importing.ImportError
import com.stanaudio.engine.peaks.Peaks
import com.stanaudio.engine.playback.PlaybackEngine
import kotlin.math.max
import kotlin.math.min

/** One colour per track slot (TRD 7.3). */
val TrackColors = listOf(
    Color(0xFF4FC3F7),
    Color(0xFFFFB74D),
    Color(0xFF81C784),
    Color(0xFFE57373),
    Color(0xFFBA68C8),
)

private val ClipRed = Color(0xFFFF5252)

/** Shortest overview width, so a few seconds of audio do not fill the whole screen. */
private const val MIN_OVERVIEW_SECONDS = 30

/** Everything the editor needs to call back into the view model. */
interface EditorActions {
    fun import()
    fun addTrack()
    fun selectTrack(trackId: String)
    fun cancelImport(jobId: String)
    fun setTrackGain(trackId: String, gainDb: Double)
    fun setTrackPan(trackId: String, pan: Double)
    fun setTrackMute(trackId: String, mute: Boolean)
    fun setTrackSolo(trackId: String, solo: Boolean)
    fun setMasterGain(gainDb: Double)
    fun togglePlay()
    fun stop()
    fun toStart()
    fun seek(frame: Long)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    project: Project?,
    selectedTrackId: String?,
    peaks: Map<String, Peaks>,
    jobs: List<ImportJob>,
    transport: PlaybackController.State,
    meters: FloatArray,
    layout: EditorLayout,
    actions: EditorActions,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(project?.name ?: stringResource(R.string.app_name)) },
                actions = {
                    TextButton(onClick = actions::import, enabled = project != null) {
                        Text(stringResource(R.string.action_import))
                    }
                },
            )
        },
        bottomBar = {
            if (project != null) TransportBar(transport, actions)
        },
    ) { padding ->
        if (project == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        val laneHeight = if (layout == EditorLayout.EXPANDED) 96.dp else 64.dp
        val totalFrames = max(
            max(ProjectEditor.lengthFrames(project), transport.positionFrames),
            MIN_OVERVIEW_SECONDS.toLong() * project.sampleRate,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(project.tracks, key = { it.id }) { track ->
                val index = project.tracks.indexOf(track)
                TrackLane(
                    track = track,
                    color = TrackColors[index % TrackColors.size],
                    selected = track.id == selectedTrackId,
                    totalFrames = totalFrames,
                    playhead = transport.positionFrames,
                    peaks = peaks,
                    meter = meters.getOrElse(index) { 0f },
                    height = laneHeight,
                    actions = actions,
                )
            }
            item {
                OutlinedButton(onClick = actions::addTrack, enabled = ProjectEditor.canAddTrack(project)) {
                    Text(stringResource(R.string.action_add_track, project.tracks.size, ProjectLimits.MAX_TRACKS))
                }
            }
            item {
                MasterStrip(project.masterGainDb, meters.getOrElse(PlaybackEngine.MASTER) { 0f }, actions)
            }
            if (project.assets.isEmpty() && jobs.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(R.string.empty_project_hint), style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = actions::import) { Text(stringResource(R.string.action_import)) }
                    }
                }
            }
            items(jobs, key = { it.id }) { job -> ImportJobRow(job, onCancel = { actions.cancelImport(job.id) }) }
            if (transport.outputError) {
                item {
                    Text(stringResource(R.string.playback_error), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun TransportBar(state: PlaybackController.State, actions: EditorActions) {
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = actions::toStart) {
                Icon(TransportIcons.ToStart, stringResource(R.string.action_to_start))
            }
            FilledIconButton(onClick = actions::togglePlay, modifier = Modifier.size(56.dp)) {
                Icon(
                    if (state.playing) TransportIcons.Pause else TransportIcons.Play,
                    stringResource(if (state.playing) R.string.action_pause else R.string.action_play),
                )
            }
            IconButton(onClick = actions::stop) {
                Icon(TransportIcons.Stop, stringResource(R.string.action_stop))
            }
            Spacer(Modifier.weight(1f))
            Text(
                "${formatTime(state.positionFrames)} / ${formatTime(state.lengthFrames)}",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun TrackLane(
    track: Track,
    color: Color,
    selected: Boolean,
    totalFrames: Long,
    playhead: Long,
    peaks: Map<String, Peaks>,
    meter: Float,
    height: Dp,
    actions: EditorActions,
) {
    val description = stringResource(R.string.track_lane_description, track.name, track.clips.size)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (selected) BorderStroke(2.dp, color) else null,
        modifier = Modifier.fillMaxWidth().clickable { actions.selectTrack(track.id) },
    ) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(color, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(
                    track.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                LevelMeter(meter, Modifier.width(64.dp).height(6.dp))
                Spacer(Modifier.width(8.dp))
                ToggleChip("M", track.mute, stringResource(R.string.action_mute)) { actions.setTrackMute(track.id, it) }
                Spacer(Modifier.width(4.dp))
                ToggleChip("S", track.solo, stringResource(R.string.action_solo)) { actions.setTrackSolo(track.id, it) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                GainSlider(
                    gainDb = track.gainDb,
                    label = stringResource(R.string.volume_of, track.name),
                    onChange = { actions.setTrackGain(track.id, it) },
                    modifier = Modifier.weight(3f),
                )
                Spacer(Modifier.width(8.dp))
                PanSlider(
                    pan = track.pan,
                    label = stringResource(R.string.pan_of, track.name),
                    onChange = { actions.setTrackPan(track.id, it) },
                    modifier = Modifier.weight(2f),
                )
            }
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .semantics { contentDescription = description }
                    .pointerInput(totalFrames, track.id) {
                        detectTapGestures { offset ->
                            actions.selectTrack(track.id)
                            actions.seek((offset.x / size.width * totalFrames).toLong())
                        }
                    },
            ) {
                drawRoundRect(color.copy(alpha = 0.06f), cornerRadius = CornerRadius(6f))
                val framesPerPx = totalFrames.toDouble() / size.width
                for (clip in track.clips.sortedBy { it.zOrder }) {
                    drawClip(clip, color, framesPerPx, peaks[clip.assetId])
                }
                val x = (playhead / framesPerPx).toFloat()
                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2f)
            }
        }
    }
}

@Composable
private fun MasterStrip(gainDb: Double, meter: Float, actions: EditorActions) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.master), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                LevelMeter(meter, Modifier.width(120.dp).height(8.dp))
            }
            GainSlider(gainDb, stringResource(R.string.master_volume), actions::setMasterGain, Modifier.fillMaxWidth())
        }
    }
}

/** Volume fader with a dB label; double-tap the label to reset to 0 dB (FR-T4). */
@Composable
private fun GainSlider(gainDb: Double, label: String, onChange: (Double) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ValueSlider(
            value = Fader.toPosition(gainDb),
            range = 0f..1f,
            onChange = { onChange(Fader.toDb(it)) },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
        )
        ResetLabel(Fader.formatDb(gainDb), Modifier.widthIn(min = 72.dp)) { onChange(0.0) }
    }
}

/** Pan slider L…C…R; double-tap the label to centre (FR-T5a). */
@Composable
private fun PanSlider(pan: Double, label: String, onChange: (Double) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ValueSlider(
            value = pan.toFloat(),
            range = -1f..1f,
            onChange = { onChange(Fader.snapPan(it)) },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
        )
        ResetLabel(Fader.formatPan(pan), Modifier.widthIn(min = 40.dp)) { onChange(0.0) }
    }
}

/** Material 3 slider driven by an external value (kept in step when it changes elsewhere, e.g. a reset). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ValueSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = remember(range) { SliderState(value, 0, range) }
    SideEffect { if (state.value != value) state.value = value }
    Slider(
        state = state,
        onValueChange = {
            state.value = it
            onChange(it)
        },
        modifier = modifier,
    )
}

@Composable
private fun ResetLabel(text: String, modifier: Modifier, onReset: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontFamily = FontFamily.Monospace,
        modifier = modifier
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onReset() }) }
            .padding(horizontal = 4.dp, vertical = 12.dp),
    )
}

@Composable
private fun ToggleChip(text: String, checked: Boolean, description: String, onChange: (Boolean) -> Unit) {
    FilledTonalIconToggleButton(
        checked = checked,
        onCheckedChange = onChange,
        modifier = Modifier.size(40.dp).semantics { contentDescription = description },
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Horizontal peak meter: green → yellow above −12 dB → red when clipping (FR-T7). */
@Composable
private fun LevelMeter(level: Float, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Canvas(modifier) {
        drawRect(track)
        val width = size.width * level.coerceIn(0f, 1f)
        val color = when {
            level > 1f -> ClipRed
            level > 0.8f -> Color(0xFFFFD54F)
            else -> Color(0xFF66BB6A)
        }
        drawRect(color, size = Size(width, size.height))
    }
}

private fun DrawScope.drawClip(clip: Clip, color: Color, framesPerPx: Double, peaks: Peaks?) {
    val left = (clip.startFrame / framesPerPx).toFloat()
    val right = (clip.endFrame / framesPerPx).toFloat()
    val width = max(right - left, 2f)
    drawRoundRect(color.copy(alpha = 0.25f), Offset(left, 0f), Size(width, size.height), CornerRadius(6f))
    drawRoundRect(color, Offset(left, 0f), Size(width, size.height), CornerRadius(6f), style = Stroke(1.5f))
    if (peaks == null) return
    val level = peaks.levelFor(framesPerPx)
    val mid = size.height / 2
    val scale = size.height / 2 / 32768f
    var x = left
    while (x < left + width) {
        val f0 = clip.sourceOffsetFrames + ((x - left) * framesPerPx).toLong()
        val b0 = (f0 / level.framesPerBin).toInt()
        val b1 = min(level.binCount, max(b0 + 1, ((f0 + framesPerPx) / level.framesPerBin).toInt()))
        if (b0 >= level.binCount) break
        var lo = 0
        var hi = 0
        for (b in b0 until b1) {
            lo = min(lo, level.min(b).toInt())
            hi = max(hi, level.max(b).toInt())
        }
        drawLine(color, Offset(x, mid - hi * scale), Offset(x, mid - lo * scale + 1f), strokeWidth = 1f)
        x += 1f
    }
}

@Composable
private fun ImportJobRow(job: ImportJob, onCancel: () -> Unit) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(job.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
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
