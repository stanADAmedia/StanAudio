package com.stanaudio.core.model

/** Pure editing operations on [Project]. Each returns a new project; invariants from TRD 6.2 are kept. */
object ProjectEditor {

    class EditException(message: String) : IllegalArgumentException(message)

    fun canAddTrack(project: Project): Boolean = project.tracks.size < ProjectLimits.MAX_TRACKS

    fun addTrack(project: Project, id: String, name: String): Project {
        if (!canAddTrack(project)) throw EditException("a project can have at most ${ProjectLimits.MAX_TRACKS} tracks")
        return project.copy(tracks = project.tracks + Track(id = id, name = name))
    }

    fun findAssetByHash(project: Project, contentHash: String): Asset? =
        project.assets.firstOrNull { it.contentHash == contentHash }

    fun addAsset(project: Project, asset: Asset): Project {
        if (project.assets.any { it.id == asset.id }) throw EditException("duplicate asset id ${asset.id}")
        return project.copy(assets = project.assets + asset)
    }

    /**
     * Places the whole asset as a new clip on [trackId] starting at [startFrame].
     * The clip goes on top of any clips it overlaps (highest zOrder).
     */
    fun addClip(project: Project, trackId: String, clipId: String, assetId: String, startFrame: Long): Project {
        val asset = project.assets.firstOrNull { it.id == assetId } ?: throw EditException("unknown asset $assetId")
        val trackIndex = project.tracks.indexOfFirst { it.id == trackId }
        if (trackIndex < 0) throw EditException("unknown track $trackId")
        val track = project.tracks[trackIndex]
        val clip = Clip(
            id = clipId,
            assetId = assetId,
            startFrame = startFrame.coerceAtLeast(0),
            lengthFrames = asset.lengthFrames,
            zOrder = (track.clips.maxOfOrNull { it.zOrder } ?: -1) + 1,
        )
        val tracks = project.tracks.toMutableList()
        tracks[trackIndex] = track.copy(clips = track.clips + clip)
        return project.copy(tracks = tracks)
    }

    /** FR-T2: removes a track with its clips. The last remaining track cannot be removed. */
    fun deleteTrack(project: Project, trackId: String): Project {
        if (project.tracks.none { it.id == trackId }) throw EditException("unknown track $trackId")
        if (project.tracks.size <= 1) throw EditException("a project needs at least one track")
        return project.copy(tracks = project.tracks.filterNot { it.id == trackId })
    }

    /** FR-T3. Blank names are ignored. */
    fun renameTrack(project: Project, trackId: String, name: String): Project {
        val clean = name.trim().take(MAX_NAME_LENGTH)
        if (clean.isEmpty()) return project
        return updateTrack(project, trackId) { it.copy(name = clean) }
    }

    /** FR-P3. Blank names are ignored. */
    fun renameProject(project: Project, name: String): Project {
        val clean = name.trim().take(MAX_NAME_LENGTH)
        return if (clean.isEmpty()) project else project.copy(name = clean)
    }

    /** Removes asset entries no clip uses (their files are deleted by ProjectStore.collectGarbage). */
    fun pruneUnusedAssets(project: Project): Project {
        val unused = unusedAssetIds(project)
        return if (unused.isEmpty()) project else project.copy(assets = project.assets.filterNot { it.id in unused })
    }

    const val MAX_NAME_LENGTH = 60

    fun setTrackGain(project: Project, trackId: String, gainDb: Double): Project =
        updateTrack(project, trackId) {
            it.copy(gainDb = gainDb.coerceIn(ProjectLimits.MIN_GAIN_DB, ProjectLimits.MAX_TRACK_GAIN_DB))
        }

    fun setTrackPan(project: Project, trackId: String, pan: Double): Project =
        updateTrack(project, trackId) { it.copy(pan = pan.coerceIn(-1.0, 1.0)) }

    fun setTrackMute(project: Project, trackId: String, mute: Boolean): Project =
        updateTrack(project, trackId) { it.copy(mute = mute) }

    fun setTrackSolo(project: Project, trackId: String, solo: Boolean): Project =
        updateTrack(project, trackId) { it.copy(solo = solo) }

    fun setMasterGain(project: Project, gainDb: Double): Project =
        project.copy(masterGainDb = gainDb.coerceIn(ProjectLimits.MIN_GAIN_DB, ProjectLimits.MAX_TRACK_GAIN_DB))

    private fun updateTrack(project: Project, trackId: String, transform: (Track) -> Track): Project {
        val index = project.tracks.indexOfFirst { it.id == trackId }
        if (index < 0) throw EditException("unknown track $trackId")
        val tracks = project.tracks.toMutableList()
        tracks[index] = transform(tracks[index])
        return project.copy(tracks = tracks)
    }

    // --- Clips (FR-E2 … FR-E10e) ------------------------------------------------------------------

    data class ClipRef(val trackIndex: Int, val clipIndex: Int, val track: Track, val clip: Clip)

    fun findClip(project: Project, clipId: String): ClipRef? {
        project.tracks.forEachIndexed { t, track ->
            val c = track.clips.indexOfFirst { it.id == clipId }
            if (c >= 0) return ClipRef(t, c, track, track.clips[c])
        }
        return null
    }

    private fun requireClip(project: Project, clipId: String) =
        findClip(project, clipId) ?: throw EditException("unknown clip $clipId")

    private fun assetLength(project: Project, clip: Clip): Long =
        project.assets.firstOrNull { it.id == clip.assetId }?.lengthFrames ?: throw EditException("unknown asset ${clip.assetId}")

    private fun topZ(track: Track) = (track.clips.maxOfOrNull { it.zOrder } ?: -1) + 1

    private fun replaceClip(project: Project, ref: ClipRef, clip: Clip): Project {
        val clips = ref.track.clips.toMutableList()
        clips[ref.clipIndex] = clip
        val tracks = project.tracks.toMutableList()
        tracks[ref.trackIndex] = ref.track.copy(clips = clips)
        return project.copy(tracks = tracks)
    }

    /** Shortens fades so that fadeIn + fadeOut fits into the clip (fade-in shrinks first). */
    private fun fitFades(clip: Clip): Clip {
        val out = clip.fadeOut.lengthFrames.coerceIn(0, clip.lengthFrames)
        val inn = clip.fadeIn.lengthFrames.coerceIn(0, clip.lengthFrames - out)
        return clip.copy(fadeIn = clip.fadeIn.copy(lengthFrames = inn), fadeOut = clip.fadeOut.copy(lengthFrames = out))
    }

    /**
     * Clips that move together with [clipId] in [ripple] mode: on its track (TRACK) or on all tracks (ALL),
     * every other clip that starts at or after it.
     */
    fun linkedClips(project: Project, clipId: String, ripple: RippleMode): Set<String> {
        val ref = findClip(project, clipId) ?: return emptySet()
        val from = ref.clip.startFrame
        val pool = when (ripple) {
            RippleMode.CLIP -> return emptySet()
            RippleMode.TRACK -> ref.track.clips
            RippleMode.ALL -> project.tracks.flatMap { it.clips }
        }
        return pool.filter { it.id != clipId && it.startFrame >= from }.map { it.id }.toSet()
    }

    /**
     * Moves a clip in time and/or to another track; it lands on top of clips it overlaps.
     * With [ripple] the later clips (see [linkedClips]) shift by the same amount on their own tracks.
     */
    fun moveClip(project: Project, clipId: String, toTrackId: String, startFrame: Long, ripple: RippleMode = RippleMode.CLIP): Project {
        val ref = requireClip(project, clipId)
        val targetIndex = project.tracks.indexOfFirst { it.id == toTrackId }
        if (targetIndex < 0) throw EditException("unknown track $toTrackId")
        val linked = linkedClips(project, clipId, ripple)
        val earliest = (project.tracks.flatMap { it.clips }.filter { it.id in linked }.map { it.startFrame } + ref.clip.startFrame).min()
        val delta = (startFrame.coerceAtLeast(0) - ref.clip.startFrame).coerceAtLeast(-earliest)
        val tracks = project.tracks.map { track ->
            track.copy(
                clips = track.clips
                    .filterNot { it.id == clipId }
                    .map { if (it.id in linked) it.copy(startFrame = it.startFrame + delta) else it },
            )
        }.toMutableList()
        val target = tracks[targetIndex]
        val moved = ref.clip.copy(startFrame = ref.clip.startFrame + delta, zOrder = topZ(target))
        tracks[targetIndex] = target.copy(clips = target.clips + moved)
        return project.copy(tracks = tracks)
    }

    /** Moves the clip's left edge to [startFrame] without moving its audio (FR-E10a). */
    fun trimClipStart(project: Project, clipId: String, startFrame: Long): Project {
        val ref = requireClip(project, clipId)
        val c = ref.clip
        val minDelta = maxOf(-c.sourceOffsetFrames, -c.startFrame)
        val maxDelta = c.lengthFrames - ProjectLimits.MIN_CLIP_FRAMES
        val delta = (startFrame - c.startFrame).coerceIn(minDelta, maxOf(minDelta, maxDelta))
        val trimmed = c.copy(
            startFrame = c.startFrame + delta,
            sourceOffsetFrames = c.sourceOffsetFrames + delta,
            lengthFrames = c.lengthFrames - delta,
        )
        return replaceClip(project, ref, fitFades(trimmed))
    }

    /** Moves the clip's right edge to [endFrame] (FR-E10a). */
    fun trimClipEnd(project: Project, clipId: String, endFrame: Long): Project {
        val ref = requireClip(project, clipId)
        val c = ref.clip
        val maxLength = assetLength(project, c) - c.sourceOffsetFrames
        val length = (endFrame - c.startFrame).coerceIn(minOf(ProjectLimits.MIN_CLIP_FRAMES, maxLength), maxLength)
        return replaceClip(project, ref, fitFades(c.copy(lengthFrames = length)))
    }

    /** True if [frame] is far enough inside the clip for both parts to be at least the minimum length. */
    fun canSplit(clip: Clip, frame: Long) =
        frame >= clip.startFrame + ProjectLimits.MIN_CLIP_FRAMES && frame <= clip.endFrame - ProjectLimits.MIN_CLIP_FRAMES

    /**
     * Cuts a clip at [frame] into two independent clips (FR-E10b). Both keep the clip gain;
     * the fade-in stays on the left part, the fade-out on the right part.
     */
    fun splitClip(project: Project, clipId: String, frame: Long, newClipId: String): Project {
        val ref = requireClip(project, clipId)
        val c = ref.clip
        if (!canSplit(c, frame)) throw EditException("cannot split clip $clipId at $frame")
        val leftLength = frame - c.startFrame
        val left = fitFades(c.copy(lengthFrames = leftLength, fadeOut = Fade(0, c.fadeOut.curve)))
        val right = fitFades(
            c.copy(
                id = newClipId,
                startFrame = frame,
                sourceOffsetFrames = c.sourceOffsetFrames + leftLength,
                lengthFrames = c.lengthFrames - leftLength,
                fadeIn = Fade(0, c.fadeIn.curve),
            ),
        )
        val clips = ref.track.clips.toMutableList()
        clips[ref.clipIndex] = left
        clips.add(ref.clipIndex + 1, right)
        val tracks = project.tracks.toMutableList()
        tracks[ref.trackIndex] = ref.track.copy(clips = clips)
        return project.copy(tracks = tracks)
    }

    /**
     * Deletes the audio between [fromFrame] and [toFrame] on the given tracks (region selection).
     * Clips inside are removed, clips crossing an edge are trimmed, a clip spanning the whole region is
     * cut in two. The gap stays (nothing moves). Pieces shorter than the minimum clip length disappear.
     * [newId] supplies ids for the right-hand pieces of cut clips.
     */
    fun deleteRange(
        project: Project,
        trackIds: Set<String>,
        fromFrame: Long,
        toFrame: Long,
        ripple: RippleMode = RippleMode.CLIP,
        newId: () -> String,
    ): Project {
        val from = minOf(fromFrame, toFrame).coerceAtLeast(0)
        val to = maxOf(fromFrame, toFrame)
        if (to <= from) return project
        val cut = deleteRangeInPlace(project, trackIds, from, to, newId)
        // Ripple: close the gap — clips at or after the end of the area move left by its length.
        val shiftTracks = when (ripple) {
            RippleMode.CLIP -> return cut
            RippleMode.TRACK -> trackIds
            RippleMode.ALL -> project.tracks.map { it.id }.toSet()
        }
        val width = to - from
        return cut.copy(
            tracks = cut.tracks.map { track ->
                if (track.id !in shiftTracks) track
                else track.copy(clips = track.clips.map { if (it.startFrame >= to) it.copy(startFrame = it.startFrame - width) else it })
            },
        )
    }

    private fun deleteRangeInPlace(project: Project, trackIds: Set<String>, from: Long, to: Long, newId: () -> String): Project {
        val min = ProjectLimits.MIN_CLIP_FRAMES
        val tracks = project.tracks.map { track ->
            if (track.id !in trackIds) return@map track
            val clips = track.clips.flatMap { c ->
                if (c.endFrame <= from || c.startFrame >= to) return@flatMap listOf(c)
                buildList {
                    if (c.startFrame < from && from - c.startFrame >= min) {
                        add(fitFades(c.copy(lengthFrames = from - c.startFrame, fadeOut = Fade(0, c.fadeOut.curve))))
                    }
                    if (c.endFrame > to && c.endFrame - to >= min) {
                        val cut = to - c.startFrame
                        val keepId = c.startFrame >= from // the left part is gone: the right part keeps the id
                        add(
                            fitFades(
                                c.copy(
                                    id = if (keepId) c.id else newId(),
                                    startFrame = to,
                                    sourceOffsetFrames = c.sourceOffsetFrames + cut,
                                    lengthFrames = c.endFrame - to,
                                    fadeIn = Fade(0, c.fadeIn.curve),
                                ),
                            ),
                        )
                    }
                }
            }
            track.copy(clips = clips)
        }
        return project.copy(tracks = tracks)
    }

    /** Copies a clip and places the copy right after it on the same track. */
    fun duplicateClip(project: Project, clipId: String, newClipId: String): Project {
        val ref = requireClip(project, clipId)
        val copy = ref.clip.copy(id = newClipId, startFrame = ref.clip.endFrame, zOrder = topZ(ref.track))
        return replaceTrackClips(project, ref, ref.track.clips + copy)
    }

    /**
     * Deletes a clip. With [ripple] the later clips close the gap: those after it move left by its
     * length, those starting inside it move to where it started.
     */
    fun deleteClip(project: Project, clipId: String, ripple: RippleMode = RippleMode.CLIP): Project {
        val ref = requireClip(project, clipId)
        val c = ref.clip
        val linked = linkedClips(project, clipId, ripple)
        val tracks = project.tracks.map { track ->
            track.copy(
                clips = track.clips.filterNot { it.id == clipId }.map {
                    if (it.id in linked) it.copy(startFrame = maxOf(c.startFrame, it.startFrame - c.lengthFrames)) else it
                },
            )
        }
        return project.copy(tracks = tracks)
    }

    fun setClipGain(project: Project, clipId: String, gainDb: Double): Project {
        val ref = requireClip(project, clipId)
        val gain = gainDb.coerceIn(ProjectLimits.MIN_GAIN_DB, ProjectLimits.MAX_CLIP_GAIN_DB)
        return replaceClip(project, ref, ref.clip.copy(gainDb = gain))
    }

    /** Sets the fade-in length (frames); it is limited so that both fades fit into the clip. */
    fun setFadeIn(project: Project, clipId: String, lengthFrames: Long, curve: FadeCurve? = null): Project {
        val ref = requireClip(project, clipId)
        val c = ref.clip
        val length = lengthFrames.coerceIn(0, c.lengthFrames - c.fadeOut.lengthFrames)
        return replaceClip(project, ref, c.copy(fadeIn = Fade(length, curve ?: c.fadeIn.curve)))
    }

    fun setFadeOut(project: Project, clipId: String, lengthFrames: Long, curve: FadeCurve? = null): Project {
        val ref = requireClip(project, clipId)
        val c = ref.clip
        val length = lengthFrames.coerceIn(0, c.lengthFrames - c.fadeIn.lengthFrames)
        return replaceClip(project, ref, c.copy(fadeOut = Fade(length, curve ?: c.fadeOut.curve)))
    }

    fun resetFades(project: Project, clipId: String): Project {
        val ref = requireClip(project, clipId)
        val c = ref.clip
        return replaceClip(project, ref, c.copy(fadeIn = Fade(0, c.fadeIn.curve), fadeOut = Fade(0, c.fadeOut.curve)))
    }

    private fun replaceTrackClips(project: Project, ref: ClipRef, clips: List<Clip>): Project {
        val tracks = project.tracks.toMutableList()
        tracks[ref.trackIndex] = ref.track.copy(clips = clips)
        return project.copy(tracks = tracks)
    }

    /** End of the last clip on the project, in frames (0 for an empty project). */
    fun lengthFrames(project: Project): Long =
        project.tracks.maxOfOrNull { track -> track.clips.maxOfOrNull { it.endFrame } ?: 0L } ?: 0L

    /** Asset ids that no clip refers to (candidates for garbage collection). */
    fun unusedAssetIds(project: Project): Set<String> {
        val used = project.tracks.flatMap { t -> t.clips.map { it.assetId } }.toSet()
        return project.assets.map { it.id }.filterNot { it in used }.toSet()
    }
}
