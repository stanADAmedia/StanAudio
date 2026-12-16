package com.stanaudio.app.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.editor.ActionButton
import com.stanaudio.app.editor.GhostButton
import com.stanaudio.app.editor.PillChoice
import com.stanaudio.app.ui.theme.Stan
import com.stanaudio.core.model.ExportFormat
import com.stanaudio.core.model.ExportSettings
import com.stanaudio.core.model.Mp3Mode
import com.stanaudio.core.model.WavBitDepth

/**
 * Export dialog (FR-X2, FR-X2a): format first, standard parameters by default, everything else
 * under "More settings". [onExport] saves to Music/StanAudio, [onSaveAs] asks where to save.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportDialog(
    settings: ExportSettings,
    projectName: String,
    onChange: (ExportSettings) -> Unit,
    onExport: () -> Unit,
    onSaveAs: () -> Unit,
    onDismiss: () -> Unit,
) {
    var advanced by rememberSaveable { mutableStateOf(false) }
    val colors = Stan.colors
    val units = ExportSpec.Units(
        stereo = stringResource(R.string.stereo),
        mono = stringResource(R.string.mono),
        kbps = stringResource(R.string.unit_kbps),
        khz = stringResource(R.string.unit_khz),
        float = stringResource(R.string.unit_float),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.export_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    ExportSpec.fileName(projectName, settings),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                PillChoice(listOf(ExportFormat.MP3 to "MP3", ExportFormat.WAV to "WAV"), settings.format, { onChange(settings.copy(format = it)) })
                Spacer(Modifier.height(8.dp))
                Text(
                    ExportSpec.summary(settings, units),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
                TextButton(onClick = { advanced = !advanced }) {
                    Text(stringResource(if (advanced) R.string.export_less else R.string.export_more), color = colors.ink)
                }
                if (advanced) {
                    Setting(stringResource(R.string.export_rate)) {
                        PillChoice(ExportSettings.SAMPLE_RATES.map { it to ExportSpec.rateLabel(it, units) }, settings.sampleRate, { onChange(settings.copy(sampleRate = it)) })
                    }
                    if (settings.format == ExportFormat.WAV) {
                        Setting(stringResource(R.string.export_bit_depth)) {
                            PillChoice(
                                listOf(WavBitDepth.PCM_16 to "16-bit", WavBitDepth.PCM_24 to "24-bit", WavBitDepth.FLOAT_32 to "32 ${units.float}"),
                                settings.wavBitDepth, { onChange(settings.copy(wavBitDepth = it)) },
                            )
                        }
                    } else {
                        Setting(stringResource(R.string.export_mp3_mode)) {
                            PillChoice(listOf(Mp3Mode.CBR to "CBR", Mp3Mode.VBR to "VBR"), settings.mp3Mode, { onChange(settings.copy(mp3Mode = it)) })
                        }
                        if (settings.mp3Mode == Mp3Mode.CBR) {
                            Setting(stringResource(R.string.export_bitrate)) {
                                PillChoice(ExportSettings.MP3_CBR_BITRATES.map { it to "$it" }, settings.mp3Bitrate, { onChange(settings.copy(mp3Bitrate = it)) })
                            }
                        } else {
                            Setting(stringResource(R.string.export_quality)) {
                                PillChoice(
                                    listOf(0 to stringResource(R.string.export_v0), 2 to stringResource(R.string.export_v2)),
                                    settings.mp3VbrQuality, { onChange(settings.copy(mp3VbrQuality = it)) },
                                )
                            }
                        }
                    }
                    Setting(stringResource(R.string.export_channels)) {
                        PillChoice(listOf(2 to stringResource(R.string.stereo), 1 to stringResource(R.string.mono)), settings.channels, { onChange(settings.copy(channels = it)) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                        Text(stringResource(R.string.export_normalize), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.normalize,
                            onCheckedChange = { onChange(settings.copy(normalize = it)) },
                            colors = SwitchDefaults.colors(checkedTrackColor = colors.ink, checkedThumbColor = colors.card),
                        )
                    }
                    TextButton(onClick = { onChange(ExportSettings()) }, enabled = settings != ExportSettings()) {
                        Text(stringResource(R.string.export_reset), color = colors.ink)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.export_where, "Music/${ExportCenter.FOLDER}"), style = MaterialTheme.typography.bodySmall, color = colors.muted)
            }
        },
        confirmButton = { ActionButton(stringResource(R.string.action_export), onExport) },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(stringResource(R.string.export_save_as), onSaveAs)
            }
        },
    )
}

@Composable
private fun Setting(label: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Stan.colors.muted)
        Spacer(Modifier.height(4.dp))
        content()
    }
}

/** Progress / result of the current export (FR-X7, FR-X8), shown above the timeline. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportStatus(
    state: ExportState,
    onCancel: () -> Unit,
    onOpen: (ExportState.Done) -> Unit,
    onShare: (ExportState.Done) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state is ExportState.Idle) return
    val colors = Stan.colors
    Surface(color = colors.card, shape = RoundedCornerShape(4.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            when (state) {
                is ExportState.Running -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.export_running), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text("${(state.fraction * 100).toInt()}%", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
                        TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = colors.ink) }
                    }
                    LinearProgressIndicator(
                        progress = { state.fraction },
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.ink,
                        trackColor = colors.hairline,
                    )
                }
                is ExportState.Done -> {
                    Text(stringResource(R.string.export_done), style = MaterialTheme.typography.titleSmall)
                    Text(
                        state.folder?.let { "$it/${state.fileName}" } ?: state.fileName,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                    )
                    if (state.limited) {
                        Text(stringResource(R.string.export_limited), style = MaterialTheme.typography.bodySmall, color = colors.ink)
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(stringResource(R.string.action_open), { onOpen(state) })
                        GhostButton(stringResource(R.string.action_share), { onShare(state) })
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_dismiss), color = colors.ink) }
                    }
                }
                is ExportState.Failed -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(
                                when (state.reason) {
                                    ExportState.Failed.Reason.EMPTY -> R.string.export_error_empty
                                    ExportState.Failed.Reason.NO_PERMISSION -> R.string.export_error_permission
                                    ExportState.Failed.Reason.IO -> R.string.export_error_io
                                },
                            ),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_dismiss), color = colors.ink) }
                    }
                }
                ExportState.Idle -> Unit
            }
        }
    }
}

