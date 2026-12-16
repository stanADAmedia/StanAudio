package com.stanaudio.app.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.importing.ImportManager.ImportJob
import com.stanaudio.app.importing.ImportManager.Phase
import com.stanaudio.app.ui.EditorLayout
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.ProjectLimits
import com.stanaudio.core.model.Track
import com.stanaudio.engine.importing.ImportError
import com.stanaudio.engine.peaks.Peaks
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

/** Shortest overview width, so a few seconds of audio do not fill the whole screen. */
private const val MIN_OVERVIEW_SECONDS = 30

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    project: Project?,
    selectedTrackId: String?,
    peaks: Map<String, Peaks>,
    jobs: List<ImportJob>,
    layout: EditorLayout,
    onImport: () -> Unit,
    onAddTrack: () -> Unit,
    onSelectTrack: (String) -> Unit,
    onCancelImport: (String) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(project?.name ?: stringResource(R.string.app_name)) },
                actions = {
                    TextButton(onClick = onImport, enabled = project != null) {
                        Text(stringResource(R.string.action_import))
                    }
                },
            )
        },
    ) { padding ->
        if (project == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        val laneHeight = if (layout == EditorLayout.EXPANDED) 96.dp else 72.dp
        val totalFrames = max(
            ProjectEditor.lengthFrames(project),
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
                    peaks = peaks,
                    height = laneHeight,
                    onClick = { onSelectTrack(track.id) },
                )
            }
            item {
                OutlinedButton(onClick = onAddTrack, enabled = ProjectEditor.canAddTrack(project)) {
                    Text(stringResource(R.string.action_add_track, project.tracks.size, ProjectLimits.MAX_TRACKS))
                }
            }
            if (project.assets.isEmpty() && jobs.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(R.string.empty_project_hint), style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = onImport) { Text(stringResource(R.string.action_import)) }
                    }
                }
            }
            items(jobs, key = { it.id }) { job -> ImportJobRow(job, onCancel = { onCancelImport(job.id) }) }
        }
    }
}

@Composable
private fun TrackLane(
    track: Track,
    color: Color,
    selected: Boolean,
    totalFrames: Long,
    peaks: Map<String, Peaks>,
    height: Dp,
    onClick: () -> Unit,
) {
    val description = stringResource(R.string.track_lane_description, track.name, track.clips.size)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (selected) BorderStroke(2.dp, color) else null,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).semantics { contentDescription = description },
    ) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(color, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(track.name, style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(6.dp))
            Canvas(Modifier.fillMaxWidth().height(height)) {
                drawRoundRect(color.copy(alpha = 0.06f), cornerRadius = CornerRadius(6f))
                val framesPerPx = totalFrames.toDouble() / size.width
                for (clip in track.clips.sortedBy { it.zOrder }) {
                    drawClip(clip, color, framesPerPx, peaks[clip.assetId])
                }
            }
        }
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
