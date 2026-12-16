package com.stanaudio.app.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.timeline.TrackColors
import com.stanaudio.app.ui.ConfirmDialog
import com.stanaudio.app.ui.EditorLayout
import com.stanaudio.app.ui.NameDialog
import com.stanaudio.core.model.Track

/** Width of the track header column for each layout (TRD 7.2). */
fun headerWidth(layout: EditorLayout): Dp = when (layout) {
    EditorLayout.COMPACT -> 84.dp
    EditorLayout.MEDIUM -> 156.dp
    EditorLayout.EXPANDED -> 232.dp
}

/** Track headers aligned with the timeline lanes. Tap a header to see all its controls. */
@Composable
fun TrackHeaders(
    tracks: List<Track>,
    layout: EditorLayout,
    selectedTrackId: String?,
    meters: FloatArray,
    rulerHeight: Dp,
    laneHeight: Dp,
    actions: EditorActions,
    onOpenTrack: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.width(headerWidth(layout))) {
        Spacer(Modifier.height(rulerHeight))
        tracks.forEachIndexed { index, track ->
            val color = TrackColors[index % TrackColors.size]
            val selected = track.id == selectedTrackId
            Row(
                Modifier
                    .height(laneHeight)
                    .fillMaxWidth()
                    .background(if (selected) color.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface)
                    .clickable(onClickLabel = stringResource(R.string.track_settings)) {
                        actions.selectTrack(track.id)
                        onOpenTrack(track.id)
                    },
            ) {
                Box(Modifier.width(4.dp).fillMaxHeight().background(color))
                Column(Modifier.padding(horizontal = 6.dp, vertical = 2.dp).fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            track.name,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    LevelMeter(meters.getOrElse(index) { 0f }, Modifier.fillMaxWidth().height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val chip = if (layout == EditorLayout.COMPACT) 32.dp else 36.dp
                        ToggleChip("M", track.mute, stringResource(R.string.action_mute), chip) { actions.setTrackMute(track.id, it) }
                        Spacer(Modifier.width(4.dp))
                        ToggleChip("S", track.solo, stringResource(R.string.action_solo), chip) { actions.setTrackSolo(track.id, it) }
                        if (layout != EditorLayout.COMPACT) {
                            GainSlider(
                                track.gainDb, stringResource(R.string.volume_of, track.name),
                                { actions.setTrackGain(track.id, it) },
                                Modifier.weight(1f).padding(start = 4.dp),
                                showValue = layout == EditorLayout.EXPANDED,
                            )
                        }
                    }
                    if (layout == EditorLayout.EXPANDED) {
                        PanSlider(track.pan, stringResource(R.string.pan_of, track.name), { actions.setTrackPan(track.id, it) })
                    }
                }
            }
        }
    }
}

/** All controls of one track as a bottom sheet: volume, pan, M/S, rename, delete (FR-T2…FR-T5a). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackSheet(track: Track, canDelete: Boolean, actions: EditorActions, onDismiss: () -> Unit) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (renaming) {
        NameDialog(
            stringResource(R.string.rename_track), track.name, stringResource(R.string.action_save),
            onConfirm = { actions.renameTrack(track.id, it); renaming = false }, onDismiss = { renaming = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            stringResource(R.string.delete_track_title),
            pluralStringResource(R.plurals.delete_track_message, track.clips.size, track.name, track.clips.size),
            stringResource(R.string.action_delete),
            onConfirm = { confirmDelete = false; onDismiss(); actions.deleteTrack(track.id) },
            onDismiss = { confirmDelete = false },
        )
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(track.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                ToggleChip("M", track.mute, stringResource(R.string.action_mute)) { actions.setTrackMute(track.id, it) }
                Spacer(Modifier.width(8.dp))
                ToggleChip("S", track.solo, stringResource(R.string.action_solo)) { actions.setTrackSolo(track.id, it) }
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.volume), style = MaterialTheme.typography.labelLarge)
            GainSlider(track.gainDb, stringResource(R.string.volume_of, track.name), { actions.setTrackGain(track.id, it) })
            Text(stringResource(R.string.pan), style = MaterialTheme.typography.labelLarge)
            PanSlider(track.pan, stringResource(R.string.pan_of, track.name), { actions.setTrackPan(track.id, it) })
            Row {
                TextButton(onClick = { renaming = true }) { Text(stringResource(R.string.rename_track)) }
                TextButton(
                    onClick = {
                        // FR-T2: ask only when the track has clips.
                        if (track.clips.isEmpty()) { onDismiss(); actions.deleteTrack(track.id) } else confirmDelete = true
                    },
                    enabled = canDelete,
                ) { Text(stringResource(R.string.delete_track), color = if (canDelete) MaterialTheme.colorScheme.error else Color.Unspecified) }
            }
        }
    }
}
