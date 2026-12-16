package com.stanaudio.app.timeline

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.RippleMode

/** A selected stretch of time on some tracks (one-finger drag on the timeline). */
data class TimeRegion(val fromFrame: Long, val toFrame: Long, val trackIds: Set<String>) {
    val start: Long get() = minOf(fromFrame, toFrame)
    val end: Long get() = maxOf(fromFrame, toFrame)
}

/** Edits the timeline asks for when a gesture ends. */
interface TimelineActions {
    fun seek(frame: Long)
    fun selectRegion(region: TimeRegion?)
    fun selectTrack(trackId: String)
    fun selectClip(clipId: String?)
    fun moveClip(clipId: String, toTrackId: String, startFrame: Long)
    fun trimClipStart(clipId: String, startFrame: Long)
    fun trimClipEnd(clipId: String, endFrame: Long)
    fun setFadeIn(clipId: String, lengthFrames: Long)
    fun setFadeOut(clipId: String, lengthFrames: Long)
}

/**
 * State of the timeline view: zoom/scroll and the drag in progress.
 * While dragging, [preview] is the project with the edit applied, drawn instead of the real one;
 * the edit is committed through [TimelineActions] when the finger lifts.
 */
@Stable
class TimelineController {

    data class Preview(val project: Project, val snapFrame: Long?)

    var viewport by mutableStateOf<TimelineViewport?>(null)
    var preview by mutableStateOf<Preview?>(null)
        private set

    /** The region being drawn by a one-finger drag (committed on release). */
    var regionPreview by mutableStateOf<TimeRegion?>(null)
        private set
    private var regionAnchor: Pair<Long, Int>? = null
    var regionSnapFrame by mutableStateOf<Long?>(null)
        private set

    /** True while a dragged finger is near the left/right edge (auto-scroll runs only then). */
    var nearEdge by mutableStateOf(false)
        private set
    var edgePx: Float = 120f

    // Inputs refreshed on every composition.
    var project: Project? = null
    var selectedClipId: String? = null
    var cursorFrame: Long = 0
    var snapEnabled: Boolean = true
    var rippleMode: RippleMode = RippleMode.CLIP
    var lanes: LaneLayout = LaneLayout(0f, 1f, 1)
    var snapThresholdPx: Float = 32f
    var gridSpacingPx: Float = 96f
    lateinit var actions: TimelineActions

    private class Drag(
        val clip: Clip,
        val part: ClipPart,
        val grabOffsetFrames: Long,
        var lastPosition: Offset,
        var commit: (() -> Unit)? = null,
    )

    private var drag: Drag? = null
    private var lastPointer: Offset = Offset.Zero
    val isDragging: Boolean get() = drag != null || regionAnchor != null

    /** Frames of content to allow scrolling over. */
    val contentFrames: Long get() = project?.let { ProjectEditor.lengthFrames(it) } ?: 0

    /** Starts dragging [part] of [clip]; returns false if nothing can be dragged there. */
    fun beginDrag(clip: Clip, part: ClipPart, position: Offset): Boolean {
        val v = viewport ?: return false
        drag = Drag(clip, part, v.frameAt(position.x) - clip.startFrame, position)
        update(position)
        return true
    }

    /** Starts a region selection at [position] (FR: select an area with one finger). */
    fun beginRegion(position: Offset) {
        val p = project ?: return
        val v = viewport ?: return
        if (p.tracks.isEmpty()) return
        val lane = lanes.nearestLane(position.y).coerceIn(0, p.tracks.lastIndex)
        regionAnchor = snapped(v.frameAt(position.x).coerceAtLeast(0), p, v).first to lane
        updateRegion(position)
    }

    /** Returns the frame snapped to, when it changed to a new target (for haptic feedback). */
    fun updateRegion(position: Offset): Long? {
        val (anchorFrame, anchorLane) = regionAnchor ?: return null
        val p = project ?: return null
        val v = viewport ?: return null
        lastPointer = position
        nearEdge = position.x < edgePx || position.x > v.widthPx - edgePx
        val (frame, snap) = snapped(v.frameAt(position.x).coerceAtLeast(0), p, v)
        val lane = lanes.nearestLane(position.y).coerceIn(0, p.tracks.lastIndex)
        val ids = p.tracks.subList(minOf(anchorLane, lane), maxOf(anchorLane, lane) + 1).map { it.id }.toSet()
        val before = regionSnapFrame
        regionPreview = TimeRegion(anchorFrame, frame, ids)
        regionSnapFrame = snap
        return snap.takeIf { it != null && it != before }
    }

    fun endRegion(commit: Boolean) {
        val r = regionPreview
        regionAnchor = null
        regionPreview = null
        regionSnapFrame = null
        nearEdge = false
        if (commit && r != null) actions.selectRegion(r.takeIf { it.end > it.start })
    }

    private fun snapped(frame: Long, p: Project, v: TimelineViewport): Pair<Long, Long?> {
        if (!snapEnabled) return frame to null
        val snap = Snapper.snap(
            longArrayOf(frame), Snapper.targets(p, null, cursorFrame),
            TimelineScale.stepFrames(v.framesPerPx, gridSpacingPx), v.framesFor(snapThresholdPx),
        )
        return (frame + snap.delta).coerceAtLeast(0) to snap.snappedTo
    }

    /** Returns the frame snapped to, when it changed to a new target (for haptic feedback). */
    fun update(position: Offset): Long? {
        val d = drag ?: return null
        val p = project ?: return null
        val v = viewport ?: return null
        d.lastPosition = position
        nearEdge = position.x < edgePx || position.x > v.widthPx - edgePx
        val frame = v.frameAt(position.x)
        val threshold = if (snapEnabled) v.framesFor(snapThresholdPx) else 0L
        val grid = TimelineScale.stepFrames(v.framesPerPx, gridSpacingPx)
        val targets = if (snapEnabled) Snapper.targets(p, d.clip.id, cursorFrame) else LongArray(0)
        val c = d.clip
        val before = preview?.snapFrame

        val (edited, snapFrame) = runCatching {
            when (d.part) {
                ClipPart.BODY -> {
                    val start = (frame - d.grabOffsetFrames).coerceAtLeast(0)
                    val snap = Snapper.snap(longArrayOf(start, start + c.lengthFrames), targets, grid.takeIf { snapEnabled }, threshold)
                    val snapped = (start + snap.delta).coerceAtLeast(0)
                    val track = p.tracks[lanes.nearestLane(position.y).coerceIn(0, p.tracks.lastIndex)]
                    d.commit = { actions.moveClip(c.id, track.id, snapped) }
                    ProjectEditor.moveClip(p, c.id, track.id, snapped, rippleMode) to snap.snappedTo
                }
                ClipPart.TRIM_START -> {
                    val snap = Snapper.snap(longArrayOf(frame), targets, grid.takeIf { snapEnabled }, threshold)
                    val f = frame + snap.delta
                    d.commit = { actions.trimClipStart(c.id, f) }
                    ProjectEditor.trimClipStart(p, c.id, f) to snap.snappedTo
                }
                ClipPart.TRIM_END -> {
                    val snap = Snapper.snap(longArrayOf(frame), targets, grid.takeIf { snapEnabled }, threshold)
                    val f = frame + snap.delta
                    d.commit = { actions.trimClipEnd(c.id, f) }
                    ProjectEditor.trimClipEnd(p, c.id, f) to snap.snappedTo
                }
                ClipPart.FADE_IN -> {
                    val length = (frame - c.startFrame).coerceAtLeast(0)
                    d.commit = { actions.setFadeIn(c.id, length) }
                    ProjectEditor.setFadeIn(p, c.id, length) to null
                }
                ClipPart.FADE_OUT -> {
                    val length = (c.endFrame - frame).coerceAtLeast(0)
                    d.commit = { actions.setFadeOut(c.id, length) }
                    ProjectEditor.setFadeOut(p, c.id, length) to null
                }
            }
        }.getOrElse { return null } // the clip vanished meanwhile (e.g. deleted)
        preview = Preview(edited, snapFrame)
        return snapFrame.takeIf { it != null && it != before }
    }

    fun endDrag(commit: Boolean) {
        val d = drag ?: return
        drag = null
        nearEdge = false
        if (commit) d.commit?.invoke()
        preview = null
    }

    /** Auto-scroll while dragging near an edge (FR-E5). Returns true if it scrolled. */
    fun autoScroll(maxSpeedPx: Float): Boolean {
        val d = drag
        val inRegion = regionAnchor != null
        if (d == null && !inRegion) return false
        val v = viewport ?: return false
        val x = d?.lastPosition?.x ?: lastPointer.x
        val speed = when {
            x < edgePx -> -maxSpeedPx * (1 - x / edgePx).coerceIn(0f, 1f)
            x > v.widthPx - edgePx -> maxSpeedPx * (1 - (v.widthPx - x) / edgePx).coerceIn(0f, 1f)
            else -> 0f
        }
        if (speed == 0f) return false
        val moved = v.scrolledBy(speed, maxOf(contentFrames, d?.clip?.endFrame ?: 0) + v.visibleFrames.toLong())
        if (moved == v) return false
        viewport = moved
        if (d != null) update(d.lastPosition) else updateRegion(lastPointer)
        return true
    }

    fun scrollBy(dxPx: Float) {
        viewport = viewport?.scrolledBy(dxPx, contentFrames)
    }

    fun zoom(focusX: Float, factor: Float) {
        viewport = viewport?.zoomedAround(focusX, factor)?.let { it.scrolledBy(0f, contentFrames) }
    }

    /** Keeps the playhead in view while playing (pages forward like a DAW). */
    fun follow(playhead: Long) {
        val v = viewport ?: return
        if (isDragging) return
        val x = v.xOf(playhead)
        if (x < 0 || x > v.widthPx * 0.95f) {
            viewport = v.copy(scrollFrames = (playhead - v.visibleFrames * 0.05).coerceAtLeast(0.0))
        }
    }
}
