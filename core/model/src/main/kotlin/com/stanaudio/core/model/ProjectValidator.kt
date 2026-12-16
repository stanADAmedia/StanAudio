package com.stanaudio.core.model

/** Checks the invariants listed in TRD 6.2. Returns a list of human-readable violations. */
object ProjectValidator {

    fun validate(project: Project): List<String> = buildList {
        if (project.tracks.size > ProjectLimits.MAX_TRACKS) {
            add("too many tracks: ${project.tracks.size} > ${ProjectLimits.MAX_TRACKS}")
        }
        val assets = project.assets.associateBy { it.id }
        project.tracks.forEach { track ->
            if (track.pan !in -1.0..1.0) add("track ${track.id}: pan ${track.pan} out of range")
            track.clips.forEach { clip ->
                val where = "clip ${clip.id}"
                val asset = assets[clip.assetId]
                if (asset == null) add("$where: unknown asset ${clip.assetId}")
                if (clip.startFrame < 0) add("$where: negative startFrame")
                if (clip.lengthFrames <= 0) add("$where: non-positive length")
                if (clip.sourceOffsetFrames < 0) add("$where: negative sourceOffsetFrames")
                if (asset != null && clip.sourceOffsetFrames + clip.lengthFrames > asset.lengthFrames) {
                    add("$where: extends past end of asset")
                }
                if (clip.fadeIn.lengthFrames < 0 || clip.fadeOut.lengthFrames < 0) add("$where: negative fade")
                if (clip.fadeIn.lengthFrames + clip.fadeOut.lengthFrames > clip.lengthFrames) {
                    add("$where: fades longer than clip")
                }
            }
        }
    }

    fun isValid(project: Project): Boolean = validate(project).isEmpty()
}
