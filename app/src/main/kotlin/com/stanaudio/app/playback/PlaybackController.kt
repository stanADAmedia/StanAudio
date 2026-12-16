package com.stanaudio.app.playback

import android.content.Context
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.ProjectStore
import com.stanaudio.engine.playback.PlaybackClip
import com.stanaudio.engine.playback.PlaybackEngine
import com.stanaudio.engine.playback.TrackParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.Closeable

/**
 * Keeps the native engine in step with the project and exposes transport state to the UI.
 * Main thread only.
 */
class PlaybackController(
    context: Context,
    private val store: ProjectStore,
    private val scope: CoroutineScope,
) : Closeable {

    data class State(
        val playing: Boolean = false,
        val positionFrames: Long = 0,
        val lengthFrames: Long = 0,
        val outputError: Boolean = false,
    )

    private val engine = PlaybackEngine()
    private val focus = AudioFocus(context) { pause() }
    private val meterSmoothing = MeterBallistics(PlaybackEngine.MAX_TRACKS + 1)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Meter levels 0…1 (−60…0 dBFS) for tracks 0…4 and master (index 5); > 1 means clipping. */
    private val _meters = MutableStateFlow(FloatArray(PlaybackEngine.MAX_TRACKS + 1))
    val meters: StateFlow<FloatArray> = _meters.asStateFlow()

    private var lastLayout: List<List<PlaybackClip>>? = null
    private var lastParams: List<TrackParams> = emptyList()
    private var lastMaster: Float? = null
    private var poller: Job? = null
    private var idleRelease: Job? = null

    /** Pushes what changed in [project] to the engine. Gains/pan/mute/solo do not rebuild the layout. */
    fun sync(project: Project) {
        val layout = PlaybackMapper.layout(project, store)
        if (layout != lastLayout) {
            engine.setLayout(layout)
            lastLayout = layout
        }
        val params = PlaybackMapper.trackParams(project)
        for (t in 0 until PlaybackEngine.MAX_TRACKS) {
            val p = params.getOrNull(t) ?: SILENT
            if (p != lastParams.getOrNull(t)) engine.setTrackParams(t, p)
        }
        lastParams = params + List(PlaybackEngine.MAX_TRACKS - params.size) { SILENT }
        val master = project.masterGainDb.toFloat()
        if (master != lastMaster) {
            engine.setMasterGain(master)
            lastMaster = master
        }
        _state.value = _state.value.copy(lengthFrames = ProjectEditor.lengthFrames(project))
    }

    fun togglePlay() = if (_state.value.playing) pause() else play()

    fun play() {
        if (_state.value.playing) return
        if (!focus.acquire()) return
        idleRelease?.cancel()
        if (!engine.play()) {
            focus.release()
            _state.value = _state.value.copy(outputError = true)
            return
        }
        _state.value = _state.value.copy(playing = true, outputError = false)
        startPolling()
    }

    fun pause() {
        if (!_state.value.playing) return
        engine.pause()
        stopped()
    }

    /** Stop: pause and return to the start. */
    fun stop() {
        engine.pause()
        engine.seek(0)
        stopped()
        _state.value = _state.value.copy(positionFrames = 0)
    }

    fun seek(frame: Long) {
        val f = frame.coerceAtLeast(0)
        engine.seek(f)
        _state.value = _state.value.copy(positionFrames = f)
    }

    /** Where an import should go: the current playhead (FR-I6). */
    val cursorFrame: Long get() = _state.value.positionFrames

    /** App goes to the background: stop playing and free the audio device. */
    fun onBackground() {
        engine.releaseOutput()
        stopped()
    }

    override fun close() {
        stopped()
        engine.close()
    }

    private fun stopped() {
        poller?.cancel()
        poller = null
        // Battery: an open output stream keeps the audio hardware awake. Close it after a while paused;
        // play() reopens it (about 50–100 ms).
        idleRelease?.cancel()
        idleRelease = scope.launch {
            delay(IDLE_RELEASE_MS)
            if (!_state.value.playing) engine.releaseOutput()
        }
        focus.release()
        meterSmoothing.reset()
        _meters.value = FloatArray(PlaybackEngine.MAX_TRACKS + 1)
        _state.value = _state.value.copy(playing = false, positionFrames = engine.position)
    }

    private fun startPolling() {
        poller?.cancel()
        poller = scope.launch {
            while (isActive) {
                delay(FRAME_MS)
                val playing = engine.isPlaying
                _meters.value = meterSmoothing.update(engine.takePeaks(), FRAME_MS)
                _state.value = _state.value.copy(positionFrames = engine.position)
                if (!playing) { // reached the end of the project
                    stopped()
                    break
                }
            }
        }
    }

    private companion object {
        const val FRAME_MS = 16L
        const val IDLE_RELEASE_MS = 30_000L
        val SILENT = TrackParams(gainDb = -96f, pan = 0f, mute = true, solo = false)
    }
}

/** Peak meter ballistics: instant attack, ~20 dB/s fall, on a −60…0 dBFS scale mapped to 0…1. */
class MeterBallistics(size: Int) {
    private val levels = FloatArray(size)

    fun update(peaks: FloatArray, elapsedMs: Long): FloatArray {
        val fall = FALL_PER_SECOND * elapsedMs / 1000f
        for (i in levels.indices) levels[i] = maxOf(toScale(peaks[i]), levels[i] - fall).coerceAtLeast(0f)
        return levels.copyOf()
    }

    fun reset() = levels.fill(0f)

    companion object {
        const val FLOOR_DB = -60f
        private const val FALL_PER_SECOND = 20f / -FLOOR_DB

        /** Linear peak → 0…1 on the meter scale; values above 1 mean the signal clipped. */
        fun toScale(peak: Float): Float {
            if (peak <= 0f) return 0f
            val db = 20f * kotlin.math.log10(peak)
            return ((db - FLOOR_DB) / -FLOOR_DB).coerceAtLeast(0f)
        }
    }
}
