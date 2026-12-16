package com.stanaudio.engine.importing

/** Mirrors stanaudio::SampleFormat in C++ (values must match). */
enum class PcmEncoding(val nativeId: Int, val bytesPerSample: Int) {
    U8(0, 1),
    S16(1, 2),
    S24(2, 3),
    S32(3, 4),
    F32(4, 4),
    F64(5, 8),
}
