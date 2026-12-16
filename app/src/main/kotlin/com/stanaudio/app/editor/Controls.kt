package com.stanaudio.app.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stanaudio.app.ui.Fader
import com.stanaudio.app.ui.theme.Stan
import com.stanaudio.core.model.ProjectLimits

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

/** Material 3 slider in ink on a hairline track, driven by an external value. */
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
    val colors = Stan.colors
    Slider(
        state = state,
        onValueChange = {
            state.value = it
            onChange(it)
        },
        colors = SliderDefaults.colors(
            thumbColor = colors.ink,
            activeTrackColor = colors.ink,
            inactiveTrackColor = colors.hairline,
        ),
        // Light-weight look: a 4 dp ink line on a hairline track and a round ink knob with a paper ring.
        thumb = {
            Box(
                Modifier
                    .size(22.dp)
                    .background(colors.card, CircleShape)
                    .padding(3.dp)
                    .background(colors.ink, CircleShape),
            )
        },
        track = { st ->
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val span = range.endInclusive - range.start
                val fraction = if (span > 0f) ((st.value - range.start) / span).coerceIn(0f, 1f) else 0f
                val r = CornerRadius(size.height / 2)
                drawRoundRect(colors.hairline, cornerRadius = r)
                drawRoundRect(colors.ink, size = Size(size.width * fraction, size.height), cornerRadius = r)
            }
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

/**
 * Pill toggle (design: active = ink fill with white bold text; inactive = 1 dp ink outline).
 * Used for M/S and for single-choice groups.
 */
@Composable
fun PillToggle(
    text: String,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    minWidth: Dp = 0.dp,
    height: Dp = 36.dp,
    role: Role = Role.Switch,
) {
    val colors = Stan.colors
    Surface(
        shape = CircleShape,
        color = if (checked) colors.ink else Color.Transparent,
        contentColor = if (checked) colors.canvas else colors.ink,
        border = if (checked) null else BorderStroke(1.dp, colors.ink),
        // The pill may look small, but its touch area is at least 48 dp (FR-E12).
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .then(modifier)
            .defaultMinSize(minWidth = maxOf(minWidth, height), minHeight = height)
            .let { m ->
                if (role == Role.RadioButton) {
                    m.selectable(selected = checked, role = role, onClick = onClick)
                } else {
                    m.toggleable(value = checked, role = role, onValueChange = { onClick() })
                }
            }
            .semantics { if (description != null) contentDescription = description },
    ) {
        Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

@Composable
fun ToggleChip(text: String, checked: Boolean, description: String, size: Dp = 36.dp, onChange: (Boolean) -> Unit) {
    PillToggle(text, checked, { onChange(!checked) }, Modifier.size(size), description = description, height = size)
}

/** A row of pills where exactly one is selected (e.g. fade curve). */
@Composable
fun <T> PillChoice(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, label) ->
            PillToggle(label, value == selected, { onSelect(value) }, height = 32.dp, role = Role.RadioButton)
        }
    }
}

/** The single amber action (design: the only filled colour for primary actions). */
@Composable
fun ActionButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = Stan.colors
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(containerColor = colors.action, contentColor = colors.onAction),
        elevation = null,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

/** Ghost button: transparent pill with a 1 dp ink outline. */
@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color? = null) {
    val c = color ?: Stan.colors.ink
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        border = BorderStroke(1.dp, if (enabled) c else c.copy(alpha = 0.3f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = c),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

/** Peak meter: lime (sound is live) → amber above −12 dB → red when clipping (FR-T7). */
@Composable
fun LevelMeter(level: Float, modifier: Modifier) {
    val colors = Stan.colors
    Canvas(modifier) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(colors.hairline, cornerRadius = r)
        val width = size.width * level.coerceIn(0f, 1f)
        val color = when {
            level > 1f -> colors.clipping
            level > 0.8f -> colors.action
            else -> colors.audio
        }
        if (width > 0f) drawRoundRect(color, size = Size(width, size.height), cornerRadius = r)
    }
}
