package com.stanaudio.engine

/** Loads libstanaudio.so exactly once. */
internal object NativeLibrary {
    init {
        System.loadLibrary("stanaudio")
    }

    fun ensureLoaded() = Unit
}
