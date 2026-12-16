package com.stanaudio.app.editor

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.ui.theme.Stan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.lerp
import com.stanaudio.app.ui.ConfirmDialog
import com.stanaudio.app.ui.EditorLayout
import com.stanaudio.app.ui.NameDialog
import com.stanaudio.core.model.Track

/** Width of the track header column for each layout (TRD 7.2). */
fun headerWidth(layout: EditorLayout): Dp = when (layout) {
    EditorLayout.COMPACT -> 112.dp
    EditorLayout.MEDIUM -> 188.dp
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
    laneScroll: ScrollState,
    actions: EditorActions,
    onOpenTrack: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Stan.colors
    Column(modifier.width(headerWidth(layout)).background(colors.canvas)) {
        Spacer(Modifier.height(rulerHeight))
        // Scrolls together with the lanes (drag here, or two fingers on the timeline).
        Column(Modifier.weight(1f).verticalScroll(laneScroll)) {
        tracks.forEachIndexed { index, track ->
            val color = colors.trackTints[index % colors.trackTints.size]
            val selected = track.id == selectedTrackId
            Row(
                Modifier
                    .height(laneHeight)
                    .fillMaxWidth()
                    .background(if (selected) lerp(colors.canvas, color, 0.22f) else colors.canvas)
                    .clickable(onClickLabel = stringResource(R.string.track_settings)) {
                        actions.selectTrack(track.id)
                        onOpenTrack(track.id)
                    },
            ) {
                Box(Modifier.width(6.dp).fillMaxHeight().background(color))
                Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth()) {
                    val meter = meters.getOrElse(index) { 0f }
                    if (layout == EditorLayout.MEDIUM) {
                        // Landscape phone: lanes are low, so name, meter and M/S share one row.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(track.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                LevelMeter(meter, Modifier.fillMaxWidth().height(4.dp))
                            }
                            ToggleChip("M", track.mute, stringResource(R.string.action_mute), 32.dp) { actions.setTrackMute(track.id, it) }
                            ToggleChip("S", track.solo, stringResource(R.string.action_solo), 32.dp) { actions.setTrackSolo(track.id, it) }
                        }
                        return@Column
                    }
                    Text(
                        track.name,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LevelMeter(meter, Modifier.fillMaxWidth().height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val chip = if (layout == EditorLayout.COMPACT) 32.dp else 36.dp
                        ToggleChip("M", track.mute, stringResource(R.string.action_mute), chip) { actions.setTrackMute(track.id, it) }
                        ToggleChip("S", track.solo, stringResource(R.string.action_solo), chip) { actions.setTrackSolo(track.id, it) }
                        if (layout == EditorLayout.EXPANDED) {
                            GainSlider(
                                track.gainDb, stringResource(R.string.volume_of, track.name),
                                { actions.setTrackGain(track.id, it) },
                                Modifier.weight(1f).padding(start = 4.dp),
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
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Stan.colors.card, tonalElevation = 0.dp) {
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
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                GhostButton(stringResource(R.string.rename_track), { renaming = true })
                GhostButton(
                    stringResource(R.string.delete_track),
                    {
                        // FR-T2: ask only when the track has clips.
                        if (track.clips.isEmpty()) { onDismiss(); actions.deleteTrack(track.id) } else confirmDelete = true
                    },
                    enabled = canDelete,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
