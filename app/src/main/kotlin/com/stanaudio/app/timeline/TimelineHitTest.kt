package com.stanaudio.app.timeline

import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.Project
import kotlin.math.abs

/** Parts of a clip a finger can grab. Handles exist only on the selected clip (FR-E10a, FR-E10d). */
enum class ClipPart { BODY, TRIM_START, TRIM_END, FADE_IN, FADE_OUT }

/**
 * Vertical layout of the timeline area: a fixed ruler on top, then equal-height lanes that scroll
 * vertically by [scrollY] when they do not all fit.
 */
data class LaneLayout(val rulerHeight: Float, val laneHeight: Float, val laneCount: Int, val scrollY: Float = 0f) {
    fun top(lane: Int) = rulerHeight + lane * laneHeight - scrollY
    fun laneAt(y: Float): Int? {
        if (y < rulerHeight) return null
        val lane = ((y - rulerHeight + scrollY) / laneHeight).toInt()
        return lane.takeIf { it in 0 until laneCount }
    }
    /** Lane under [y], clamped to the existing lanes (for dragging between tracks). */
    fun nearestLane(y: Float): Int = ((y - rulerHeight + scrollY) / laneHeight).toInt().coerceIn(0, laneCount - 1)

    /** Height of the band at the top of a lane where the fade handles are. */
    val fadeBand: Float get() = laneHeight * 0.4f
}

data class Hit(val inRuler: Boolean, val lane: Int?, val clip: Clip?, val part: ClipPart?)

object TimelineHitTest {

    fun hit(
        project: Project,
        viewport: TimelineViewport,
        lanes: LaneLayout,
        x: Float,
        y: Float,
        selectedClipId: String?,
        handlePx: Float,
    ): Hit {
        val lane = lanes.laneAt(y) ?: return Hit(inRuler = y < lanes.rulerHeight, lane = null, clip = null, part = null)
        val track = project.tracks.getOrNull(lane) ?: return Hit(false, lane, null, null)
        val laneTop = lanes.top(lane)

        // The selected clip's handles come first, even where it lies under another clip.
        track.clips.firstOrNull { it.id == selectedClipId }?.let { selected ->
            handleAt(selected, viewport, x, y - laneTop, lanes.fadeBand, handlePx)?.let { return Hit(false, lane, selected, it) }
        }
        val frame = viewport.frameAt(x)
        val body = track.clips
            .filter { frame >= it.startFrame && frame < it.endFrame }
            .maxByOrNull { it.zOrder }
        return Hit(false, lane, body, body?.let { ClipPart.BODY })
    }

    private fun handleAt(clip: Clip, viewport: TimelineViewport, x: Float, yInLane: Float, fadeBand: Float, handlePx: Float): ClipPart? {
        val left = viewport.xOf(clip.startFrame)
        val right = viewport.xOf(clip.endFrame)
        if (x < left - handlePx || x > right + handlePx) return null
        if (yInLane <= fadeBand) {
            val fadeInX = viewport.xOf(clip.startFrame + clip.fadeIn.lengthFrames)
            val fadeOutX = viewport.xOf(clip.endFrame - clip.fadeOut.lengthFrames)
            val dIn = abs(x - fadeInX)
            val dOut = abs(x - fadeOutX)
            if (dIn <= handlePx || dOut <= handlePx) return if (dIn <= dOut) ClipPart.FADE_IN else ClipPart.FADE_OUT
        }
        val dStart = abs(x - left)
        val dEnd = abs(x - right)
        if (dStart <= handlePx || dEnd <= handlePx) return if (dStart <= dEnd) ClipPart.TRIM_START else ClipPart.TRIM_END
        return null
    }
}
