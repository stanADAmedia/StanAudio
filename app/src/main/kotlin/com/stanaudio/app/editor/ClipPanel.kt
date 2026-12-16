package com.stanaudio.app.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.ui.formatTime
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.FadeCurve
import com.stanaudio.core.model.ProjectLimits

/** Properties and actions of the selected clip (FR-E10). [compact] is the phone version. */
@Composable
fun ClipPanel(
    clip: Clip,
    name: String,
    canSplit: Boolean,
    compact: Boolean,
    actions: EditorActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(formatTime(clip.lengthFrames), style = MaterialTheme.typography.labelMedium)
        }
        GainSlider(
            clip.gainDb, stringResource(R.string.clip_volume), { actions.setClipGain(clip.id, it) },
            maxDb = ProjectLimits.MAX_CLIP_GAIN_DB,
        )
        if (compact) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FadeCurvePicker(stringResource(R.string.fade_in), clip.fadeIn.curve, Modifier.weight(1f)) { actions.setFadeInCurve(clip.id, it) }
                FadeCurvePicker(stringResource(R.string.fade_out), clip.fadeOut.curve, Modifier.weight(1f)) { actions.setFadeOutCurve(clip.id, it) }
            }
        } else {
            FadeCurvePicker(stringResource(R.string.fade_in), clip.fadeIn.curve) { actions.setFadeInCurve(clip.id, it) }
            Spacer(Modifier.height(6.dp))
            FadeCurvePicker(stringResource(R.string.fade_out), clip.fadeOut.curve) { actions.setFadeOutCurve(clip.id, it) }
        }
        Spacer(Modifier.height(4.dp))
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = actions::splitAtCursor, enabled = canSplit) { Text(stringResource(R.string.action_split)) }
            TextButton(onClick = { actions.duplicateClip(clip.id) }) { Text(stringResource(R.string.action_duplicate)) }
            TextButton(onClick = { actions.resetFades(clip.id) }, enabled = clip.fadeIn.lengthFrames + clip.fadeOut.lengthFrames > 0) {
                Text(stringResource(R.string.action_reset_fades))
            }
            TextButton(onClick = { actions.deleteClip(clip.id) }) {
                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun FadeCurvePicker(label: String, curve: FadeCurve, modifier: Modifier = Modifier, onChange: (FadeCurve) -> Unit) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        val options = listOf(
            FadeCurve.LINEAR to R.string.curve_linear,
            FadeCurve.LOGARITHMIC to R.string.curve_log,
            FadeCurve.S_CURVE to R.string.curve_s,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(36.dp)) {
            options.forEachIndexed { i, (value, text) ->
                SegmentedButton(
                    selected = curve == value,
                    onClick = { onChange(value) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    icon = {},
                ) { Text(stringResource(text), style = MaterialTheme.typography.labelSmall, maxLines = 1) }
            }
        }
    }
}

@Composable
fun SelectClipHint(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.select_clip_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(12.dp).width(240.dp),
    )
}
