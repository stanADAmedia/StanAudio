package com.stanaudio.core.model

/**
 * A copied piece of a project (copy / cut / paste): clips positioned relative to the fragment start,
 * one list per track, keeping the vertical distance between tracks. [assets] are the assets those
 * clips use, so the fragment can be pasted into another project too.
 */
data class Fragment(
    val sourceProjectId: String,
    val lengthFrames: Long,
    /** tracks[i] = clips for the i-th track below the target track; clip.startFrame is relative. */
    val tracks: List<List<Clip>>,
    val assets: List<Asset>,
) {
    val isEmpty: Boolean get() = tracks.all { it.isEmpty() }
}

object Fragments {

    /**
     * Copies the area [from, to) on [trackIds]: clips crossing the edges are cut to it. A fade that
     * is cut away is dropped (the anti-click micro fade covers the new edge).
     */
    fun copyRegion(project: Project, trackIds: Set<String>, from: Long, to: Long): Fragment {
        val start = minOf(from, to).coerceAtLeast(0)
        val end = maxOf(from, to)
        val first = project.tracks.indexOfFirst { it.id in trackIds }.coerceAtLeast(0)
        val last = project.tracks.indexOfLast { it.id in trackIds }.coerceAtLeast(first)
        val rows = (first..last).map { i ->
            val track = project.tracks[i]
            if (track.id !in trackIds) return@map emptyList()
            track.clips.mapNotNull { c ->
                val a = maxOf(c.startFrame, start)
                val b = minOf(c.endFrame, end)
                if (b - a < ProjectLimits.MIN_CLIP_FRAMES) return@mapNotNull null
                c.copy(
                    startFrame = a - start,
                    sourceOffsetFrames = c.sourceOffsetFrames + (a - c.startFrame),
                    lengthFrames = b - a,
                    fadeIn = if (a == c.startFrame) c.fadeIn else Fade(0, c.fadeIn.curve),
                    fadeOut = if (b == c.endFrame) c.fadeOut else Fade(0, c.fadeOut.curve),
                ).let(::fitFades)
            }
        }
        val used = rows.flatten().map { it.assetId }.toSet()
        return Fragment(project.id, end - start, rows, project.assets.filter { it.id in used })
    }

    /** Copies one clip as a fragment starting at its own start. */
    fun copyClip(project: Project, clipId: String): Fragment? {
        val ref = ProjectEditor.findClip(project, clipId) ?: return null
        val clip = ref.clip.copy(startFrame = 0)
        return Fragment(project.id, clip.lengthFrames, listOf(listOf(clip)), project.assets.filter { it.id == clip.assetId })
    }

    /**
     * Pastes [fragment] at [atFrame], its first row on the track at [trackIndex]; rows below the last
     * track go onto the last track. With ripple TRACK/ALL the fragment is *inserted*: clips at or after
     * [atFrame] on the target tracks (TRACK) or on all tracks (ALL) move right by its length.
     * The fragment's assets must already be in the project (or are added from [Fragment.assets]).
     */
    fun paste(
        project: Project,
        fragment: Fragment,
        trackIndex: Int,
        atFrame: Long,
        ripple: RippleMode,
        newId: () -> String,
    ): Project {
        if (project.tracks.isEmpty() || fragment.isEmpty) return project
        val at = atFrame.coerceAtLeast(0)
        val base = trackIndex.coerceIn(0, project.tracks.lastIndex)
        val targets = fragment.tracks.indices.map { (base + it).coerceAtMost(project.tracks.lastIndex) }
        val shifted = when (ripple) {
            RippleMode.CLIP -> emptySet()
            RippleMode.TRACK -> targets.filterIndexed { i, _ -> fragment.tracks[i].isNotEmpty() }.toSet()
            RippleMode.ALL -> project.tracks.indices.toSet()
        }
        val knownAssets = project.assets.map { it.id }.toSet()
        val tracks = project.tracks.mapIndexed { index, track ->
            var clips = track.clips
            if (index in shifted) {
                clips = clips.map { if (it.startFrame >= at) it.copy(startFrame = it.startFrame + fragment.lengthFrames) else it }
            }
            var z = (clips.maxOfOrNull { it.zOrder } ?: -1) + 1
            val pasted = fragment.tracks.withIndex()
                .filter { (row, _) -> targets[row] == index }
                .flatMap { it.value }
                .map { c -> c.copy(id = newId(), startFrame = at + c.startFrame, zOrder = z++) }
            track.copy(clips = clips + pasted)
        }
        val newAssets = fragment.assets.filter { it.id !in knownAssets }
        return project.copy(tracks = tracks, assets = project.assets + newAssets)
    }

    private fun fitFades(c: Clip): Clip {
        val out = c.fadeOut.lengthFrames.coerceIn(0, c.lengthFrames)
        val inn = c.fadeIn.lengthFrames.coerceIn(0, c.lengthFrames - out)
        return c.copy(fadeIn = c.fadeIn.copy(lengthFrames = inn), fadeOut = c.fadeOut.copy(lengthFrames = out))
    }
}
