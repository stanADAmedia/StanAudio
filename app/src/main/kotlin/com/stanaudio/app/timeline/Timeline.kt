package com.stanaudio.app.timeline

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.FadeCurve
import com.stanaudio.core.model.Project
import com.stanaudio.engine.peaks.Peaks
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Timeline lane colours, one per track slot (TRD 7.3). */
val TrackColors = listOf(
    Color(0xFF4FC3F7),
    Color(0xFFFFB74D),
    Color(0xFF81C784),
    Color(0xFFE57373),
    Color(0xFFBA68C8),
)

private val SnapColor = Color(0xFFFFEB3B)

/** Clips whose audio file is missing (TRD 10). */
private val MissingColor = Color(0xFF757575)

/**
 * The editing timeline (TRD 4.4): ruler + one lane per track, clips with waveforms and fades.
 *
 * Gestures (one finger):
 *  - tap ruler/empty lane: move the playhead; tap a clip: select it
 *  - swipe: scroll (with fling); long press on a clip (~0.4 s, with vibration) then move: drag the clip
 *    in time and between tracks; on the selected clip, its edge/fade handles drag straight away
 * Two fingers: pinch to zoom, move to scroll.
 */
@Composable
fun Timeline(
    project: Project,
    peaks: Map<String, Peaks>,
    playhead: Long,
    playing: Boolean,
    selectedTrackId: String?,
    selectedClipId: String?,
    snapEnabled: Boolean,
    missingAssetIds: Set<String>,
    laneHeight: Dp,
    rulerHeight: Dp,
    actions: TimelineActions,
    description: String,
    modifier: Modifier = Modifier,
    controller: TimelineController = remember { TimelineController() },
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    val surface = androidx.compose.material3.MaterialTheme.colorScheme

    controller.project = project
    controller.selectedClipId = selectedClipId
    controller.cursorFrame = playhead
    controller.snapEnabled = snapEnabled
    controller.actions = actions
    with(density) {
        controller.lanes = LaneLayout(rulerHeight.toPx(), laneHeight.toPx(), project.tracks.size.coerceAtLeast(1))
        controller.snapThresholdPx = 12.dp.toPx()
        controller.gridSpacingPx = 48.dp.toPx()
    }
    val handlePx = with(density) { 24.dp.toPx() }
    val current by rememberUpdatedState(controller)

    LaunchedEffect(playhead, playing) { if (playing) controller.follow(playhead) }

    // Auto-scroll while a dragged finger rests near an edge (FR-E5).
    controller.edgePx = with(density) { 40.dp.toPx() }
    LaunchedEffect(controller.nearEdge) {
        val speed = with(density) { 12.dp.toPx() }
        while (controller.nearEdge) {
            withFrameNanos { }
            controller.autoScroll(speed)
        }
    }

    val fling = remember { arrayOfNulls<Job>(1) }
    Canvas(
        modifier
            .clipToBounds()
            .semantics { contentDescription = description }
            .onSizeChanged { size ->
                val w = size.width.toFloat()
                controller.viewport = controller.viewport?.withWidth(w) ?: TimelineViewport.fitting(controller.contentFrames, w)
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val c = current
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fling[0]?.cancel()
                    val p = c.project ?: return@awaitEachGesture
                    val v = c.viewport ?: return@awaitEachGesture
                    val hit = TimelineHitTest.hit(p, v, c.lanes, down.position.x, down.position.y, c.selectedClipId, handlePx)

                    // Handles of the selected clip: drag at once.
                    if (hit.clip != null && hit.part != null && hit.part != ClipPart.BODY) {
                        down.consume()
                        c.beginDrag(hit.clip, hit.part, down.position)
                        trackDrag(down, c) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                        return@awaitEachGesture
                    }

                    // Otherwise wait: tap, scroll, pinch or long press.
                    val velocity = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                    var moved = false
                    var lifted = false
                    var pinch = false
                    val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                pinch = true
                                return@withTimeoutOrNull
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull
                            if (!change.pressed) {
                                lifted = true
                                return@withTimeoutOrNull
                            }
                            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                return@withTimeoutOrNull
                            }
                        }
                    }
                    when {
                        pinch -> pinchZoom(c)
                        lifted -> onTap(hit, p, v, down.position.x, c.actions)
                        moved -> {
                            val vx = scroll(down, c, velocity)
                            if (vx != 0f) {
                                fling[0] = scope.launch {
                                    var last = 0f
                                    AnimationState(0f, -vx).animateDecay(exponentialDecay()) {
                                        current.scrollBy(value - last)
                                        last = value
                                    }
                                }
                            }
                        }
                        decided == null && hit.clip != null -> { // long press on a clip: pick it up
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            c.actions.selectClip(hit.clip.id)
                            c.beginDrag(hit.clip, ClipPart.BODY, down.position)
                            trackDrag(down, c) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                        }
                        else -> Unit
                    }
                }
            },
    ) {
        val v = controller.viewport ?: return@Canvas
        val shown = controller.preview?.project ?: project
        val lanes = controller.lanes
        drawLanes(shown, lanes, selectedTrackId, surface.surface, surface.surfaceVariant)
        drawGrid(v, lanes, surface.onSurface.copy(alpha = 0.07f), with(density) { 48.dp.toPx() })
        val nameStyle = TextStyle(color = Color.White, fontSize = 11.sp)
        val anySolo = shown.tracks.any { it.solo }
        shown.tracks.forEachIndexed { index, track ->
            val top = lanes.top(index)
            // Tracks that are not heard (muted, or not soloed while another is) are drawn dimmed.
            val audible = !track.mute && (!anySolo || track.solo)
            val base = TrackColors[index % TrackColors.size]
            val color = if (audible) base else base.copy(alpha = 0.35f).compositeOver(surface.surface)
            clipRect(0f, top, size.width, top + lanes.laneHeight) {
                for (clip in track.clips.sortedBy { it.zOrder }) {
                    val name = shown.assets.firstOrNull { it.id == clip.assetId }?.originalName.orEmpty()
                    val missing = clip.assetId in missingAssetIds
                    drawClip(
                        clip, if (missing) "⚠ $name" else name, if (missing) MissingColor else color, v, top, lanes.laneHeight,
                        if (missing) null else peaks[clip.assetId], clip.id == selectedClipId, textMeasurer, nameStyle,
                    )
                }
            }
        }
        drawRuler(v, lanes.rulerHeight, textMeasurer, surface.surfaceVariant, surface.onSurfaceVariant, with(density) { 80.dp.toPx() })
        controller.preview?.snapFrame?.let { snap ->
            val x = v.xOf(snap)
            drawLine(SnapColor, Offset(x, 0f), Offset(x, size.height), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
        val px = v.xOf(playhead)
        drawLine(Color.White, Offset(px, 0f), Offset(px, lanes.top(shown.tracks.size)), 2f)
        val tri = Path().apply {
            moveTo(px - 10f, 0f); lineTo(px + 10f, 0f); lineTo(px, lanes.rulerHeight * 0.6f); close()
        }
        drawPath(tri, Color.White)
    }
}

/** Follows the finger until it lifts; commits the drag (or cancels it if the gesture is cancelled). */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.trackDrag(
    down: PointerInputChange,
    controller: TimelineController,
    onSnap: () -> Unit,
) {
    var pointer = down.id
    var committed = false
    try {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == pointer } ?: event.changes.firstOrNull { it.pressed }
            if (change == null || !change.pressed) {
                committed = true
                controller.endDrag(commit = true)
                return
            }
            pointer = change.id
            change.consume()
            if (controller.update(change.position) != null) onSnap()
        }
    } finally {
        if (!committed) controller.endDrag(commit = false) // gesture cancelled: drop the preview
    }
}

/** One-finger horizontal scroll; returns the release velocity (px/s) for a fling. */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.scroll(
    down: PointerInputChange,
    controller: TimelineController,
    velocity: VelocityTracker,
): Float {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.count { it.pressed } >= 2) {
            pinchZoom(controller)
            return 0f
        }
        val change = event.changes.firstOrNull { it.id == down.id } ?: return 0f
        if (!change.pressed) return velocity.calculateVelocity().x
        velocity.addPosition(change.uptimeMillis, change.position)
        controller.scrollBy(-change.positionChange().x)
        change.consume()
    }
}

/** Two-finger pinch zoom and pan (FR-E8). */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.pinchZoom(controller: TimelineController) {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.count { it.pressed } < 2) return
        val zoom = event.calculateZoom()
        val pan = event.calculatePan()
        val centroid = event.calculateCentroid(useCurrent = true)
        if (zoom != 1f) controller.zoom(centroid.x, zoom)
        if (pan.x != 0f) controller.scrollBy(-pan.x)
        event.changes.forEach { it.consume() }
    }
}

private fun onTap(hit: Hit, project: Project, v: TimelineViewport, x: Float, actions: TimelineActions) {
    val lane = hit.lane
    if (lane != null) project.tracks.getOrNull(lane)?.let { actions.selectTrack(it.id) }
    if (hit.clip != null) {
        actions.selectClip(hit.clip.id)
    } else {
        actions.selectClip(null)
        actions.seek(v.frameAt(x).coerceAtLeast(0))
    }
}

// --- Drawing ------------------------------------------------------------------------------------

private fun DrawScope.drawLanes(project: Project, lanes: LaneLayout, selectedTrackId: String?, base: Color, alt: Color) {
    project.tracks.forEachIndexed { i, track ->
        val color = when {
            track.id == selectedTrackId -> TrackColors[i % TrackColors.size].copy(alpha = 0.10f).compositeOver(base)
            i % 2 == 0 -> base
            else -> alt.copy(alpha = 0.35f).compositeOver(base)
        }
        drawRect(color, Offset(0f, lanes.top(i)), Size(size.width, lanes.laneHeight))
    }
}

private fun Color.compositeOver(background: Color): Color {
    val a = alpha
    return Color(red * a + background.red * (1 - a), green * a + background.green * (1 - a), blue * a + background.blue * (1 - a), 1f)
}

private fun DrawScope.drawGrid(v: TimelineViewport, lanes: LaneLayout, color: Color, spacingPx: Float) {
    val step = TimelineScale.stepFrames(v.framesPerPx, spacingPx)
    var f = (v.scrollFrames / step).toLong() * step
    val end = v.scrollFrames + v.visibleFrames
    while (f <= end) {
        val x = v.xOf(f)
        drawLine(color, Offset(x, lanes.rulerHeight), Offset(x, size.height), 1f)
        f += step
    }
}

private fun DrawScope.drawRuler(
    v: TimelineViewport,
    height: Float,
    measurer: TextMeasurer,
    background: Color,
    foreground: Color,
    labelSpacingPx: Float,
) {
    drawRect(background, size = Size(size.width, height))
    val step = TimelineScale.stepFrames(v.framesPerPx, labelSpacingPx)
    val minor = step / 5
    val style = TextStyle(color = foreground, fontSize = 10.sp)
    var f = (v.scrollFrames / minor).toLong() * minor
    val end = v.scrollFrames + v.visibleFrames
    while (f <= end) {
        val x = v.xOf(f)
        val major = f % step == 0L
        drawLine(foreground.copy(alpha = if (major) 0.8f else 0.35f), Offset(x, height * (if (major) 0.45f else 0.75f)), Offset(x, height), 1f)
        if (major) {
            val text = measurer.measure(TimelineScale.label(f, step), style)
            drawText(text, topLeft = Offset(x + 3f, 1f))
        }
        f += minor
    }
}

private fun DrawScope.drawClip(
    clip: Clip,
    name: String,
    color: Color,
    v: TimelineViewport,
    top: Float,
    height: Float,
    peaks: Peaks?,
    selected: Boolean,
    measurer: TextMeasurer,
    nameStyle: TextStyle,
) {
    val left = v.xOf(clip.startFrame)
    val right = v.xOf(clip.endFrame)
    if (right < 0 || left > size.width) return
    val width = max(right - left, 2f)
    val inset = 2f
    val body = Size(width, height - 2 * inset)
    val origin = Offset(left, top + inset)
    drawRoundRect(color.copy(alpha = 0.28f), origin, body, CornerRadius(8f))

    // Waveform, scaled by the clip gain so louder clips look louder.
    val gain = if (clip.gainDb <= -96) 0f else 10f.pow(clip.gainDb.toFloat() / 20f)
    if (peaks != null && gain > 0f) {
        val level = peaks.levelFor(v.framesPerPx)
        val mid = top + height / 2
        val scale = (height / 2 - inset) / 32768f * gain
        val x0 = max(left, 0f)
        val x1 = min(left + width, size.width)
        var x = x0
        while (x < x1) {
            val f0 = clip.sourceOffsetFrames + ((x - left) * v.framesPerPx).toLong()
            val b0 = (f0 / level.framesPerBin).toInt()
            if (b0 >= level.binCount) break
            val b1 = min(level.binCount, max(b0 + 1, ((f0 + v.framesPerPx) / level.framesPerBin).toInt()))
            var lo = 0
            var hi = 0
            for (b in b0 until b1) {
                lo = min(lo, level.min(b).toInt())
                hi = max(hi, level.max(b).toInt())
            }
            val yTop = max(top + inset, mid - hi * scale)
            val yBottom = min(top + height - inset, mid - lo * scale + 1f)
            drawLine(color, Offset(x, yTop), Offset(x, yBottom), 1f)
            x += 1f
        }
    }

    drawFade(clip, v, top + inset, height - 2 * inset, fadeIn = true)
    drawFade(clip, v, top + inset, height - 2 * inset, fadeIn = false)

    if (width > 40f) {
        val text = measurer.measure(
            name, nameStyle, overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = (width - 12f).toInt().coerceAtLeast(1)),
        )
        drawText(text, topLeft = Offset(max(left, 0f) + 6f, top + inset + 2f))
    }

    drawRoundRect(
        if (selected) Color.White else color, origin, body, CornerRadius(8f),
        style = Stroke(if (selected) 4f else 1.5f),
    )
    if (selected) {
        // Trim handles on the edges, fade handles at the top (TRD FR-E10a, FR-E10d).
        val handleH = height * 0.4f
        val mid = top + height / 2
        for (x in listOf(left, left + width)) {
            drawRoundRect(Color.White, Offset(x - 4f, mid - handleH / 2), Size(8f, handleH), CornerRadius(4f))
        }
        val fadeY = top + inset + 10f
        drawCircle(Color.White, 9f, Offset(v.xOf(clip.startFrame + clip.fadeIn.lengthFrames), fadeY))
        drawCircle(Color.White, 9f, Offset(v.xOf(clip.endFrame - clip.fadeOut.lengthFrames), fadeY))
    }
}

/** Darkens the faded part and draws the gain curve on top. */
private fun DrawScope.drawFade(clip: Clip, v: TimelineViewport, top: Float, height: Float, fadeIn: Boolean) {
    val fade = if (fadeIn) clip.fadeIn else clip.fadeOut
    if (fade.lengthFrames <= 0) return
    val startX = v.xOf(if (fadeIn) clip.startFrame else clip.endFrame - fade.lengthFrames)
    val endX = v.xOf(if (fadeIn) clip.startFrame + fade.lengthFrames else clip.endFrame)
    val steps = ((endX - startX) / 3f).toInt().coerceIn(2, 200)
    val curve = Path()
    val shade = Path()
    for (i in 0..steps) {
        val t = i / steps.toFloat()
        val x = startX + (endX - startX) * t
        val g = curveGain(fade.curve, if (fadeIn) t else 1 - t)
        val y = top + height * (1 - g)
        if (i == 0) {
            curve.moveTo(x, y); shade.moveTo(x, top); shade.lineTo(x, y)
        } else {
            curve.lineTo(x, y); shade.lineTo(x, y)
        }
    }
    shade.lineTo(endX, top)
    shade.close()
    drawPath(shade, Color.Black.copy(alpha = 0.35f))
    drawPath(curve, Color.White.copy(alpha = 0.9f), style = Stroke(2f))
}

/** Same curves as the engine (stanaudio/Fades.h). */
fun curveGain(curve: FadeCurve, x: Float): Float {
    if (x <= 0f) return 0f
    if (x >= 1f) return 1f
    return when (curve) {
        FadeCurve.LINEAR -> x
        FadeCurve.LOGARITHMIC -> (10f.pow(3f * (x - 1f)) - 0.001f) / 0.999f
        FadeCurve.S_CURVE -> 0.5f - 0.5f * kotlin.math.cos(Math.PI.toFloat() * x)
    }
}
