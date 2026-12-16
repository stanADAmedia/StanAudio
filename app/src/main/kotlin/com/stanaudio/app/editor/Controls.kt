package com.stanaudio.app.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stanaudio.app.ui.Fader
import com.stanaudio.core.model.ProjectLimits

private val ClipRed = Color(0xFFFF5252)

/** Volume fader with a dB label; double-tap the label to reset to 0 dB (FR-T4, FR-E10c). */
@Composable
fun GainSlider(
    gainDb: Double,
    label: String,
    onChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    maxDb: Double = ProjectLimits.MAX_TRACK_GAIN_DB,
    showValue: Boolean = true,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ValueSlider(
            value = Fader.toPosition(gainDb, maxDb),
            range = 0f..1f,
            onChange = { onChange(Fader.toDb(it, maxDb)) },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
        )
        if (showValue) ResetLabel(Fader.formatDb(gainDb), Modifier.widthIn(min = 64.dp)) { onChange(0.0) }
    }
}

/** Pan slider L…C…R; double-tap the label to centre (FR-T5a). */
@Composable
fun PanSlider(pan: Double, label: String, onChange: (Double) -> Unit, modifier: Modifier = Modifier) {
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
fun ValueSlider(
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
fun ResetLabel(text: String, modifier: Modifier, onReset: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
        modifier = modifier
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onReset() }) }
            .padding(horizontal = 4.dp, vertical = 12.dp),
    )
}

@Composable
fun ToggleChip(text: String, checked: Boolean, description: String, size: Dp = 40.dp, onChange: (Boolean) -> Unit) {
    FilledTonalIconToggleButton(
        checked = checked,
        onCheckedChange = onChange,
        modifier = Modifier.size(size).semantics { contentDescription = description },
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Horizontal peak meter: green → yellow above −12 dB → red when clipping (FR-T7). */
@Composable
fun LevelMeter(level: Float, modifier: Modifier) {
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
