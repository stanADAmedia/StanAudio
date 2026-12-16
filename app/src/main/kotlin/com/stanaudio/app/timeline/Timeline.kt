package com.stanaudio.app.timeline

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stanaudio.app.ui.theme.Inter
import com.stanaudio.app.ui.theme.Stan
import com.stanaudio.app.ui.theme.StanColors
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.Crossfades
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.RippleMode
import com.stanaudio.core.model.FadeCurve
import com.stanaudio.core.model.Project
import com.stanaudio.engine.peaks.Peaks
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The editing timeline (TRD 4.4): ruler + one lane per track, clips with waveforms and fades.
 *
 * One finger:
 *  - tap ruler/empty lane: move the playhead; tap a clip: select it
 *  - drag across lanes: select a region (time × touched tracks); drag on the ruler: scrub the playhead
 *  - long press on a clip (~0.4 s, with vibration), then move: drag the clip in time and between tracks
 *  - on the selected clip, its edge/fade handles drag straight away
 * Two fingers: move to scroll (with fling), pinch to zoom.
 */
@Composable
fun Timeline(
    project: Project,
    peaks: Map<String, Peaks>,
    playhead: Long,
    playing: Boolean,
    selectedTrackId: String?,
    selectedClipId: String?,
    region: TimeRegion?,
    snapEnabled: Boolean,
    missingAssetIds: Set<String>,
    rippleMode: RippleMode,
    laneHeight: Dp,
    rulerHeight: Dp,
    /** Vertical scroll of the lanes, shared with the track headers. */
    laneScroll: ScrollState,
    actions: TimelineActions,
    description: String,
    modifier: Modifier = Modifier,
    controller: TimelineController = remember { TimelineController() },
    /** TalkBack alternatives to the gestures (select clips, nudge, move between tracks…). */
    accessibilityActions: List<CustomAccessibilityAction> = emptyList(),
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    val colors = Stan.colors

    controller.project = project
    controller.selectedClipId = selectedClipId
    controller.cursorFrame = playhead
    controller.snapEnabled = snapEnabled
    controller.rippleMode = rippleMode
    controller.actions = actions
    with(density) {
        controller.lanes = LaneLayout(rulerHeight.toPx(), laneHeight.toPx(), project.tracks.size.coerceAtLeast(1), laneScroll.value.toFloat())
        controller.snapThresholdPx = 12.dp.toPx()
        controller.gridSpacingPx = 48.dp.toPx()
        controller.edgePx = 40.dp.toPx()
    }
    val handlePx = with(density) { 24.dp.toPx() }
    val current by rememberUpdatedState(controller)

    LaunchedEffect(playhead, playing) { if (playing) controller.follow(playhead) }

    // Auto-scroll while a dragged finger rests near an edge (FR-E5).
    LaunchedEffect(controller.nearEdge) {
        val speed = with(density) { 12.dp.toPx() }
        while (controller.nearEdge) {
            withFrameNanos { }
            controller.autoScroll(speed)
        }
    }

    val fling = remember { arrayOfNulls<Job>(1) }
    val snapHaptic = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    Canvas(
        modifier
            .clipToBounds()
            .semantics {
                contentDescription = description
                customActions = accessibilityActions
            }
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
                        trackClipDrag(down, c, snapHaptic)
                        return@awaitEachGesture
                    }

                    // Otherwise decide: tap, one-finger drag, two fingers or long press.
                    var moved = false
                    var lifted = false
                    var twoFingers = false
                    val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                twoFingers = true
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
                        twoFingers -> {
                            val vx = twoFingerScrollZoom(c) { dy -> laneScroll.dispatchRawDelta(-dy) }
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
                        lifted -> onTap(hit, p, v, down.position.x, c.actions)
                        moved && hit.inRuler -> scrub(down, c)
                        moved -> {
                            c.beginRegion(down.position)
                            trackRegion(down, c, snapHaptic)
                        }
                        decided == null && hit.clip != null -> { // long press on a clip: pick it up
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            c.actions.selectClip(hit.clip.id)
                            c.beginDrag(hit.clip, ClipPart.BODY, down.position)
                            trackClipDrag(down, c, snapHaptic)
                        }
                        else -> waitUntilUp() // long press on an empty place: nothing
                    }
                }
            },
    ) {
        val v = controller.viewport ?: return@Canvas
        val shown = controller.preview?.project ?: project
        val lanes = controller.lanes
        drawLanes(shown, lanes, selectedTrackId, colors)
        drawGrid(v, lanes, colors.hairline.copy(alpha = 0.6f), with(density) { 48.dp.toPx() })
        val nameStyle = TextStyle(color = colors.waveformInk, fontSize = 11.sp, fontFamily = Inter, fontWeight = FontWeight.Bold)
        val anySolo = shown.tracks.any { it.solo }
        // Clips that will move together with the selected one (сцепка), marked before any drag.
        val linked = selectedClipId?.let { ProjectEditor.linkedClips(project, it, rippleMode) }.orEmpty()
        shown.tracks.forEachIndexed { index, track ->
            val top = lanes.top(index)
            // Tracks that are not heard (muted, or not soloed while another is) are drawn faded.
            val audible = !track.mute && (!anySolo || track.solo)
            val tint = colors.trackTints[index % colors.trackTints.size]
            clipRect(0f, top, size.width, top + lanes.laneHeight) {
                for (clip in track.clips.sortedBy { it.zOrder }) {
                    val name = shown.assets.firstOrNull { it.id == clip.assetId }?.originalName.orEmpty()
                    val missing = clip.assetId in missingAssetIds
                    drawClip(
                        clip = clip,
                        name = if (missing) "⚠ $name" else name,
                        tint = if (missing) colors.hairline else tint,
                        faded = !audible,
                        v = v, top = top, height = lanes.laneHeight,
                        peaks = if (missing) null else peaks[clip.assetId],
                        selected = clip.id == selectedClipId,
                        colors = colors, measurer = textMeasurer, nameStyle = nameStyle,
                    )
                    if (clip.id in linked) drawLinkMark(clip, v, top, lanes.laneHeight, colors)
                }
                drawCrossfades(track, v, top, lanes.laneHeight, colors)
            }
        }
        (controller.regionPreview ?: region)?.let { drawRegion(it, shown, v, lanes, colors) }
        drawRuler(v, lanes.rulerHeight, textMeasurer, colors, with(density) { 80.dp.toPx() })
        (controller.preview?.snapFrame ?: controller.regionSnapFrame)?.let { snap ->
            val x = v.xOf(snap)
            drawLine(colors.action, Offset(x, 0f), Offset(x, size.height), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
        drawPlayhead(v.xOf(playhead), lanes.top(shown.tracks.size), lanes.rulerHeight, playing, colors)
    }
}

// --- Gestures -------------------------------------------------------------------------------------

/** Follows the finger until it lifts; commits the drag (or drops it if the gesture is cancelled). */
private suspend fun AwaitPointerEventScope.trackClipDrag(down: PointerInputChange, controller: TimelineController, onSnap: () -> Unit) {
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
        if (!committed) controller.endDrag(commit = false)
    }
}

private suspend fun AwaitPointerEventScope.trackRegion(down: PointerInputChange, controller: TimelineController, onSnap: () -> Unit) {
    var committed = false
    try {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null || !change.pressed) {
                committed = true
                controller.endRegion(commit = true)
                return
            }
            change.consume()
            if (controller.updateRegion(change.position) != null) onSnap()
        }
    } finally {
        if (!committed) controller.endRegion(commit = false)
    }
}

/** Dragging along the ruler moves the playhead. */
private suspend fun AwaitPointerEventScope.scrub(down: PointerInputChange, controller: TimelineController) {
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id } ?: return
        if (!change.pressed) return
        change.consume()
        val v = controller.viewport ?: return
        controller.actions.seek(v.frameAt(change.position.x).coerceAtLeast(0))
    }
}

/** Two fingers: pan to scroll, pinch to zoom (FR-E8). Returns the release velocity (px/s) for a fling. */
private suspend fun AwaitPointerEventScope.twoFingerScrollZoom(controller: TimelineController, scrollLanes: (Float) -> Unit): Float {
    val velocity = VelocityTracker()
    var velocityX = 0f
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.count { it.pressed }
        if (pressed < 2) {
            velocityX = velocity.calculateVelocity().x
            break
        }
        val zoom = event.calculateZoom()
        val pan = event.calculatePan()
        val centroid = event.calculateCentroid(useCurrent = true)
        if (zoom != 1f) controller.zoom(centroid.x, zoom)
        if (pan.x != 0f) controller.scrollBy(-pan.x)
        if (pan.y != 0f) scrollLanes(pan.y)
        velocity.addPosition(event.changes.first().uptimeMillis, centroid)
        event.changes.forEach { it.consume() }
    }
    waitUntilUp()
    return velocityX
}

/** Swallows events until every finger has lifted. */
private suspend fun AwaitPointerEventScope.waitUntilUp() {
    while (true) {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
        if (event.changes.none { it.pressed }) return
    }
}

private fun onTap(hit: Hit, project: Project, v: TimelineViewport, x: Float, actions: TimelineActions) {
    val lane = hit.lane
    if (lane != null) project.tracks.getOrNull(lane)?.let { actions.selectTrack(it.id) }
    actions.selectRegion(null)
    if (hit.clip != null) {
        actions.selectClip(hit.clip.id)
    } else {
        actions.selectClip(null)
        actions.seek(v.frameAt(x).coerceAtLeast(0))
    }
}

// --- Drawing --------------------------------------------------------------------------------------

private fun DrawScope.drawLanes(project: Project, lanes: LaneLayout, selectedTrackId: String?, colors: StanColors) {
    project.tracks.forEachIndexed { i, track ->
        val top = lanes.top(i)
        val color = if (track.id == selectedTrackId) {
            lerp(colors.canvas, colors.trackTints[i % colors.trackTints.size], 0.22f)
        } else {
            colors.canvas
        }
        drawRect(color, Offset(0f, top), Size(size.width, lanes.laneHeight))
        drawLine(colors.hairline, Offset(0f, top + lanes.laneHeight), Offset(size.width, top + lanes.laneHeight), 1f)
    }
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

private fun DrawScope.drawRuler(v: TimelineViewport, height: Float, measurer: TextMeasurer, colors: StanColors, labelSpacingPx: Float) {
    drawRect(colors.canvas, size = Size(size.width, height))
    drawLine(colors.hairline, Offset(0f, height), Offset(size.width, height), 1f)
    val step = TimelineScale.stepFrames(v.framesPerPx, labelSpacingPx)
    val minor = step / 5
    val style = TextStyle(color = colors.muted, fontSize = 10.sp, fontFamily = Inter)
    var f = (v.scrollFrames / minor).toLong() * minor
    val end = v.scrollFrames + v.visibleFrames
    while (f <= end) {
        val x = v.xOf(f)
        val major = f % step == 0L
        drawLine(colors.muted.copy(alpha = if (major) 0.9f else 0.4f), Offset(x, height * (if (major) 0.5f else 0.78f)), Offset(x, height), 1f)
        if (major) drawText(measurer.measure(TimelineScale.label(f, step), style), topLeft = Offset(x + 3f, 2f))
        f += minor
    }
}

/** Playhead: ink while stopped; the head turns lime while sound is playing. */
private fun DrawScope.drawPlayhead(x: Float, bottom: Float, rulerHeight: Float, playing: Boolean, colors: StanColors) {
    drawLine(colors.ink, Offset(x, 0f), Offset(x, bottom), 2f)
    val head = Path().apply { moveTo(x - 9f, 0f); lineTo(x + 9f, 0f); lineTo(x, rulerHeight * 0.6f); close() }
    drawPath(head, if (playing) colors.audio else colors.ink)
    if (playing) drawPath(head, colors.ink, style = Stroke(1.5f))
}

private fun DrawScope.drawRegion(region: TimeRegion, project: Project, v: TimelineViewport, lanes: LaneLayout, colors: StanColors) {
    val left = v.xOf(region.start)
    val right = v.xOf(region.end)
    project.tracks.forEachIndexed { i, track ->
        if (track.id !in region.trackIds) return@forEachIndexed
        val top = lanes.top(i)
        drawRect(colors.ink.copy(alpha = 0.10f), Offset(left, top), Size(right - left, lanes.laneHeight))
    }
    val lanesIn = project.tracks.indices.filter { project.tracks[it].id in region.trackIds }
    if (lanesIn.isEmpty()) return
    val top = lanes.top(lanesIn.first())
    val bottom = lanes.top(lanesIn.last()) + lanes.laneHeight
    drawRect(
        colors.ink, Offset(left, top), Size(right - left, bottom - top),
        style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
    )
    // Mark the selected time on the ruler too.
    drawRect(colors.ink.copy(alpha = 0.18f), Offset(left, 0f), Size(right - left, lanes.rulerHeight))
}

private fun DrawScope.drawClip(
    clip: Clip,
    name: String,
    tint: Color,
    faded: Boolean,
    v: TimelineViewport,
    top: Float,
    height: Float,
    peaks: Peaks?,
    selected: Boolean,
    colors: StanColors,
    measurer: TextMeasurer,
    nameStyle: TextStyle,
) {
    val left = v.xOf(clip.startFrame)
    val right = v.xOf(clip.endFrame)
    if (right < 0 || left > size.width) return
    val width = max(right - left, 2f)
    val inset = 3f
    val body = Size(width, height - 2 * inset)
    val origin = Offset(left, top + inset)
    val radius = CornerRadius(4.dp.toPx())
    val fill = if (faded) lerp(colors.canvas, tint, 0.45f) else tint
    val ink = colors.waveformInk.copy(alpha = if (faded) 0.35f else 1f)
    drawRoundRect(fill, origin, body, radius)

    // Waveform in ink on the pastel panel, scaled by the clip gain so louder clips look louder.
    val gain = if (clip.gainDb <= -96) 0f else 10f.pow(clip.gainDb.toFloat() / 20f)
    if (peaks != null && gain > 0f) {
        val level = peaks.levelFor(v.framesPerPx)
        val waveTop = top + inset + 18f // leave room for the name
        val waveHeight = height - 2 * inset - 22f
        val mid = waveTop + waveHeight / 2
        val scale = (waveHeight / 2) / 32768f * gain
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
            val yTop = max(waveTop, mid - hi * scale)
            val yBottom = min(waveTop + waveHeight, mid - lo * scale + 1f)
            drawLine(ink, Offset(x, yTop), Offset(x, yBottom), 1f)
            x += 1f
        }
    }

    drawFade(clip, v, top + inset, height - 2 * inset, fadeIn = true, colors)
    drawFade(clip, v, top + inset, height - 2 * inset, fadeIn = false, colors)

    if (width > 40f) {
        val text = measurer.measure(
            name, nameStyle.copy(color = ink), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = (width - 12f).toInt().coerceAtLeast(1)),
        )
        drawText(text, topLeft = Offset(max(left, 0f) + 6f, top + inset + 2f))
    }

    if (selected) {
        drawRoundRect(colors.ink, origin, body, radius, style = Stroke(3f))
        // Trim handles on the edges, fade handles at the top (FR-E10a, FR-E10d): ink pills on white rings.
        val handleH = height * 0.4f
        val mid = top + height / 2
        for (x in listOf(left, left + width)) {
            drawRoundRect(colors.card, Offset(x - 6f, mid - handleH / 2 - 2f), Size(12f, handleH + 4f), CornerRadius(6f))
            drawRoundRect(colors.ink, Offset(x - 4f, mid - handleH / 2), Size(8f, handleH), CornerRadius(4f))
        }
        val fadeY = top + inset + 10f
        for (fx in listOf(v.xOf(clip.startFrame + clip.fadeIn.lengthFrames), v.xOf(clip.endFrame - clip.fadeOut.lengthFrames))) {
            drawCircle(colors.card, 11f, Offset(fx, fadeY))
            drawCircle(colors.ink, 8f, Offset(fx, fadeY))
        }
    } else {
        drawRoundRect(colors.waveformInk.copy(alpha = 0.18f), origin, body, radius, style = Stroke(1f))
    }
}

/** Dashed outline and an arrow: this clip moves along with the selected one. */
private fun DrawScope.drawLinkMark(clip: Clip, v: TimelineViewport, top: Float, height: Float, colors: StanColors) {
    val left = v.xOf(clip.startFrame)
    val right = v.xOf(clip.endFrame)
    drawRoundRect(
        colors.ink, Offset(left, top + 3f), Size(max(right - left, 2f), height - 6f), CornerRadius(4.dp.toPx()),
        style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
    )
    val y = top + height - 14f
    val x = left + 8f
    val arrow = Path().apply {
        moveTo(x, y - 5f); lineTo(x + 12f, y - 5f); lineTo(x + 12f, y - 10f); lineTo(x + 22f, y)
        lineTo(x + 12f, y + 10f); lineTo(x + 12f, y + 5f); lineTo(x, y + 5f); close()
    }
    drawPath(arrow, colors.ink)
}

/** Overlapping clips on a track crossfade automatically: draw the two equal-power curves as an X. */
private fun DrawScope.drawCrossfades(track: com.stanaudio.core.model.Track, v: TimelineViewport, top: Float, height: Float, colors: StanColors) {
    val fades = Crossfades.of(track)
    for (clip in track.clips) {
        val len = fades[clip.id]?.inFrames ?: continue
        if (len <= 0) continue
        val x0 = v.xOf(clip.startFrame)
        val x1 = v.xOf(clip.startFrame + len)
        if (x1 < 0 || x0 > size.width) continue
        val y0 = top + 3f
        val h = height - 6f
        val steps = ((x1 - x0) / 3f).toInt().coerceIn(2, 120)
        val rising = Path()
        val falling = Path()
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val x = x0 + (x1 - x0) * t
            val up = kotlin.math.sin(1.5707963f * t)
            val down = kotlin.math.cos(1.5707963f * t)
            if (i == 0) { rising.moveTo(x, y0 + h * (1 - up)); falling.moveTo(x, y0 + h * (1 - down)) } else {
                rising.lineTo(x, y0 + h * (1 - up)); falling.lineTo(x, y0 + h * (1 - down))
            }
        }
        drawRect(colors.card.copy(alpha = 0.35f), Offset(x0, y0), Size(x1 - x0, h))
        drawPath(rising, colors.waveformInk, style = Stroke(2.5f))
        drawPath(falling, colors.waveformInk, style = Stroke(2.5f))
    }
}

/** Shades the faded part and draws the gain curve. */
private fun DrawScope.drawFade(clip: Clip, v: TimelineViewport, top: Float, height: Float, fadeIn: Boolean, colors: StanColors) {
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
    drawPath(shade, colors.canvas.copy(alpha = 0.55f))
    drawPath(curve, colors.waveformInk, style = Stroke(2f))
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
