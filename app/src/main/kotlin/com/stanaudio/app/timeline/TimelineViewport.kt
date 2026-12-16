package com.stanaudio.app.timeline

import com.stanaudio.core.model.ProjectLimits
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Horizontal mapping between project frames and screen pixels of the timeline area.
 * [scrollFrames] is the frame at the left edge; [framesPerPx] is the zoom.
 */
data class TimelineViewport(val scrollFrames: Double, val framesPerPx: Double, val widthPx: Float) {

    val visibleFrames: Double get() = framesPerPx * widthPx

    fun xOf(frame: Long): Float = ((frame - scrollFrames) / framesPerPx).toFloat()
    fun frameAt(x: Float): Long = (scrollFrames + x * framesPerPx).roundToLong()
    fun framesFor(px: Float): Long = (px * framesPerPx).roundToLong()

    /** Zooms by [factor] (>1 = zoom in) keeping the frame under [focusX] in place (pinch, FR-E8). */
    fun zoomedAround(focusX: Float, factor: Float): TimelineViewport {
        val focusFrame = scrollFrames + focusX * framesPerPx
        val fpp = (framesPerPx / factor).coerceIn(minFramesPerPx(widthPx), maxFramesPerPx(widthPx))
        return copy(framesPerPx = fpp, scrollFrames = (focusFrame - focusX * fpp).coerceAtLeast(0.0))
    }

    fun scrolledBy(dxPx: Float, contentFrames: Long): TimelineViewport =
        copy(scrollFrames = (scrollFrames + dxPx * framesPerPx).coerceIn(0.0, maxScroll(contentFrames)))

    /** Scrolling may go a little past the end of the project, so there is room to drop clips. */
    fun maxScroll(contentFrames: Long): Double = maxOf(0.0, contentFrames + visibleFrames * 0.5 - visibleFrames)

    fun withWidth(width: Float): TimelineViewport =
        if (width == widthPx || width <= 0f) this else copy(widthPx = width)

    companion object {
        /** FR-E8: from about 10 ms to about 10 minutes across the screen. */
        const val MIN_VISIBLE_FRAMES = ProjectLimits.SAMPLE_RATE / 100.0
        const val MAX_VISIBLE_FRAMES = 10 * 60.0 * ProjectLimits.SAMPLE_RATE

        fun minFramesPerPx(width: Float) = MIN_VISIBLE_FRAMES / width.coerceAtLeast(1f)
        fun maxFramesPerPx(width: Float) = MAX_VISIBLE_FRAMES / width.coerceAtLeast(1f)

        /** Shows the whole project (at least 30 s) with some room after it. */
        fun fitting(contentFrames: Long, width: Float): TimelineViewport {
            val frames = maxOf(contentFrames * 1.1, 30.0 * ProjectLimits.SAMPLE_RATE)
            val fpp = (frames / width.coerceAtLeast(1f)).coerceIn(minFramesPerPx(width), maxFramesPerPx(width))
            return TimelineViewport(0.0, fpp, width)
        }
    }
}

/** Grid and ruler steps for a zoom level (FR-E4: 0.1 s / 0.5 s / 1 s … depending on zoom). */
object TimelineScale {
    private val STEPS_SECONDS = doubleArrayOf(0.01, 0.05, 0.1, 0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0)

    /** Smallest step whose lines are at least [minSpacingPx] apart. */
    fun stepFrames(framesPerPx: Double, minSpacingPx: Float): Long {
        val rate = ProjectLimits.SAMPLE_RATE
        val step = STEPS_SECONDS.firstOrNull { it * rate / framesPerPx >= minSpacingPx } ?: STEPS_SECONDS.last()
        return (step * rate).roundToLong()
    }

    /** Ruler label for [frame]; shows as many decimals as the step needs. */
    fun label(frame: Long, stepFrames: Long): String {
        val rate = ProjectLimits.SAMPLE_RATE
        val seconds = frame.toDouble() / rate
        val minutes = (seconds / 60).toLong()
        val rest = seconds - minutes * 60
        return when {
            stepFrames >= rate -> String.format(Locale.ROOT, "%d:%02d", minutes, rest.roundToLong())
            stepFrames >= rate / 10 -> String.format(Locale.ROOT, "%d:%04.1f", minutes, rest)
            else -> String.format(Locale.ROOT, "%d:%05.2f", minutes, rest)
        }
    }
}

/** Magnetic snapping of dragged edges to other clips, the cursor, zero and the grid (FR-E4). */
object Snapper {

    data class Result(val delta: Long, val snappedTo: Long?)

    /** Snap targets: 0, the cursor and both edges of every clip except [excludeClipId]. Sorted. */
    fun targets(project: com.stanaudio.core.model.Project, excludeClipId: String?, cursor: Long): LongArray {
        val set = sortedSetOf(0L, cursor)
        for (track in project.tracks) for (clip in track.clips) {
            if (clip.id == excludeClipId) continue
            set += clip.startFrame
            set += clip.endFrame
        }
        return set.toLongArray()
    }

    /**
     * Finds the smallest shift that puts one of [edges] onto a target within [threshold] frames.
     * Object targets win over the grid; with nothing in range the shift is 0.
     */
    fun snap(edges: LongArray, targets: LongArray, gridStep: Long?, threshold: Long): Result {
        var best: Result? = null
        for (edge in edges) {
            val target = nearest(targets, edge) ?: continue
            val d = target - edge
            if (abs(d) <= threshold && (best == null || abs(d) < abs(best.delta))) best = Result(d, target)
        }
        if (best != null) return best
        if (gridStep != null && gridStep > 0) {
            for (edge in edges) {
                val line = Math.round(edge.toDouble() / gridStep) * gridStep
                val d = line - edge
                if (abs(d) <= threshold && (best == null || abs(d) < abs(best.delta))) best = Result(d, line)
            }
        }
        return best ?: Result(0, null)
    }

    private fun nearest(sorted: LongArray, value: Long): Long? {
        if (sorted.isEmpty()) return null
        var i = java.util.Arrays.binarySearch(sorted, value)
        if (i >= 0) return sorted[i]
        i = -i - 1
        val before = sorted.getOrNull(i - 1)
        val after = sorted.getOrNull(i)
        return when {
            before == null -> after
            after == null -> before
            value - before <= after - value -> before
            else -> after
        }
    }
}
