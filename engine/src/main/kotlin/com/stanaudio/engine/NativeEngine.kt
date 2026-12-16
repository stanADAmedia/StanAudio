package com.stanaudio.engine

/** Information about the native engine library (libstanaudio.so). */
object NativeEngine {
    init {
        NativeLibrary.ensureLoaded()
    }

    /** Versions of the bundled native libraries, e.g. "Oboe 1.11.2 · LAME 3.100". */
    val versionInfo: String get() = nativeVersionInfo()

    private external fun nativeVersionInfo(): String
}
