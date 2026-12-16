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

    /** End of the last clip on the project, in frames (0 for an empty project). */
    fun lengthFrames(project: Project): Long =
        project.tracks.maxOfOrNull { track -> track.clips.maxOfOrNull { it.endFrame } ?: 0L } ?: 0L

    /** Asset ids that no clip refers to (candidates for garbage collection). */
    fun unusedAssetIds(project: Project): Set<String> {
        val used = project.tracks.flatMap { t -> t.clips.map { it.assetId } }.toSet()
        return project.assets.map { it.id }.filterNot { it in used }.toSet()
    }
}
