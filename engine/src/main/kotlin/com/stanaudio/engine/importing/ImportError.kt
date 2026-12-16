package com.stanaudio.engine.importing

/** Why an import failed (TRD FR-I7, FR-I9, section 10). */
enum class ImportError {
    /** Not MP3/WAV/M4A, or a codec/encoding the device cannot decode. */
    UNSUPPORTED_FORMAT,

    /** The file is damaged or truncated. */
    CORRUPT,

    /** Longer than [ImportLimits.MAX_DURATION_US]. */
    TOO_LONG,

    /** Not enough free storage for the converted file. */
    NOT_ENOUGH_SPACE,

    /** The file could not be read or the output could not be written. */
    IO,
}

class ImportException(val error: ImportError, message: String? = null, cause: Throwable? = null) :
    Exception(message ?: error.name, cause)

object ImportLimits {
    /** FR-I9: one file may be at most 60 minutes long. */
    const val MAX_DURATION_US: Long = 60L * 60 * 1_000_000
    const val PROJECT_SAMPLE_RATE = 44_100
    const val MAX_OUTPUT_FRAMES: Long = MAX_DURATION_US / 1_000_000 * PROJECT_SAMPLE_RATE

    /** Bytes per second of the project format (16-bit stereo, 44.1 kHz). */
    const val PROJECT_BYTES_PER_SECOND: Long = PROJECT_SAMPLE_RATE * 4L

    /** Extra free space kept on top of the estimate. */
    const val SPACE_MARGIN_BYTES: Long = 50L * 1024 * 1024

    fun requiredBytes(durationUs: Long): Long =
        durationUs / 1_000 * PROJECT_BYTES_PER_SECOND / 1_000 * 11 / 10 + SPACE_MARGIN_BYTES
}
