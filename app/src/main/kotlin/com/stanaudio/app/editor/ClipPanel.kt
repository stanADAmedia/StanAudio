package com.stanaudio.app.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.timeline.TimeRegion
import com.stanaudio.app.ui.formatTime
import com.stanaudio.app.ui.theme.Stan
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.FadeCurve
import com.stanaudio.core.model.ProjectLimits

/** Properties and actions of the selected clip (FR-E10). [compact] is the phone version. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipPanel(
    clip: Clip,
    name: String,
    canSplit: Boolean,
    compact: Boolean,
    actions: EditorActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                formatTime(clip.lengthFrames),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = Stan.colors.muted,
            )
        }
        GainSlider(
            clip.gainDb, stringResource(R.string.clip_volume), { actions.setClipGain(clip.id, it) },
            maxDb = ProjectLimits.MAX_CLIP_GAIN_DB,
        )
        val curves = listOf(
            FadeCurve.LINEAR to stringResource(R.string.curve_linear),
            FadeCurve.LOGARITHMIC to stringResource(R.string.curve_log),
            FadeCurve.S_CURVE to stringResource(R.string.curve_s),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column {
                Text(stringResource(R.string.fade_in), style = MaterialTheme.typography.bodySmall, color = Stan.colors.muted)
                PillChoice(curves, clip.fadeIn.curve, { actions.setFadeInCurve(clip.id, it) })
            }
            Column {
                Text(stringResource(R.string.fade_out), style = MaterialTheme.typography.bodySmall, color = Stan.colors.muted)
                PillChoice(curves, clip.fadeOut.curve, { actions.setFadeOutCurve(clip.id, it) })
            }
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GhostButton(stringResource(R.string.action_split), actions::splitAtCursor, enabled = canSplit)
            GhostButton(stringResource(R.string.action_duplicate), { actions.duplicateClip(clip.id) })
            GhostButton(
                stringResource(R.string.action_reset_fades), { actions.resetFades(clip.id) },
                enabled = clip.fadeIn.lengthFrames + clip.fadeOut.lengthFrames > 0,
            )
            GhostButton(stringResource(R.string.action_delete), { actions.deleteClip(clip.id) }, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** The region selected with a one-finger drag: what it covers and what can be done with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RegionPanel(region: TimeRegion, actions: EditorActions, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(stringResource(R.string.region_title), style = MaterialTheme.typography.titleSmall)
        Text(
            "${formatTime(region.start)} – ${formatTime(region.end)} · " +
                pluralStringResource(R.plurals.tracks, region.trackIds.size, region.trackIds.size),
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = Stan.colors.muted,
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(stringResource(R.string.action_delete_region), actions::deleteRegion, color = MaterialTheme.colorScheme.error)
            GhostButton(stringResource(R.string.action_clear_selection), { actions.selectRegion(null) })
        }
    }
}

@Composable
fun SelectClipHint(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.select_clip_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = Stan.colors.muted,
        modifier = modifier.padding(16.dp).width(260.dp),
    )
}
