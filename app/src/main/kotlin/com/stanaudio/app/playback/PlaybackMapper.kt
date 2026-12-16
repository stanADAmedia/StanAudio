package com.stanaudio.app.playback

import com.stanaudio.core.model.Crossfades
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectStore
import com.stanaudio.engine.playback.PlaybackClip
import com.stanaudio.engine.playback.TrackParams

/** Translates the project model into what the native mixer needs. */
object PlaybackMapper {

    fun layout(project: Project, store: ProjectStore): List<List<PlaybackClip>> {
        val assets = project.assets.associateBy { it.id }
        return project.tracks.map { track ->
            val crossfades = Crossfades.of(track)
            track.clips.sortedBy { it.zOrder }.mapNotNull { clip ->
                val asset = assets[clip.assetId] ?: return@mapNotNull null
                PlaybackClip(
                    assetPath = store.assetWav(project.id, asset.id).absolutePath,
                    startFrame = clip.startFrame,
                    sourceOffsetFrames = clip.sourceOffsetFrames,
                    lengthFrames = clip.lengthFrames,
                    gainDb = clip.gainDb.toFloat(),
                    fadeInFrames = clip.fadeIn.lengthFrames,
                    fadeOutFrames = clip.fadeOut.lengthFrames,
                    fadeInCurve = clip.fadeIn.curve.ordinal,
                    fadeOutCurve = clip.fadeOut.curve.ordinal,
                    crossfadeInFrames = crossfades[clip.id]?.inFrames ?: 0,
                    crossfadeOutFrames = crossfades[clip.id]?.outFrames ?: 0,
                )
            }
        }
    }

    fun trackParams(project: Project): List<TrackParams> = project.tracks.map {
        TrackParams(gainDb = it.gainDb.toFloat(), pan = it.pan.toFloat(), mute = it.mute, solo = it.solo)
    }
}
