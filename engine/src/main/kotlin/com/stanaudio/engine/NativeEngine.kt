package com.stanaudio.engine

/**
 * Kotlin facade over the C++ audio engine (libstanaudio.so).
 * In M0 it only exposes library versions and a self-test tone.
 */
object NativeEngine {
    init {
        System.loadLibrary("stanaudio")
    }

    /** Versions of the bundled native libraries, e.g. "Oboe 1.11.2 · LAME 3.100". */
    val versionInfo: String get() = nativeVersionInfo()

    /** Starts a 440 Hz, −12 dB tone through Oboe. Returns false if the audio stream failed to open. */
    fun startTestTone(): Boolean = nativeStartTestTone()

    fun stop() = nativeStop()

    private external fun nativeVersionInfo(): String
    private external fun nativeStartTestTone(): Boolean
    private external fun nativeStop()
}
