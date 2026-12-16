package com.stanaudio.engine.importing

import com.stanaudio.engine.NativeLibrary
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer

/**
 * Kotlin handle to the native converter: decoded PCM in, project-format WAV + peaks out.
 * Not thread-safe; use from one coroutine.
 */
class ImportConverter private constructor(private var handle: Long, val frameBytes: Int) : Closeable {

    data class Result(val frames: Long, val lossless: Boolean)

    fun write(buffer: ByteBuffer, offset: Int, size: Int) {
        if (size == 0) return
        val status = if (buffer.isDirect) {
            nativeWriteDirect(handle, buffer, offset, size)
        } else {
            nativeWriteArray(handle, buffer.array(), buffer.arrayOffset() + offset, size)
        }
        check(status)
    }

    fun write(bytes: ByteArray, offset: Int, size: Int) {
        if (size == 0) return
        check(nativeWriteArray(handle, bytes, offset, size))
    }

    fun finish(): Result {
        check(nativeFinish(handle))
        return Result(nativeFramesWritten(handle), nativeIsLossless(handle))
    }

    /** Stops and deletes the output files. */
    fun abort() = nativeAbort(handle)

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private fun check(status: Int) {
        when (status) {
            STATUS_OK -> Unit
            STATUS_TOO_LONG -> throw ImportException(ImportError.TOO_LONG)
            STATUS_INVALID_FORMAT -> throw ImportException(ImportError.UNSUPPORTED_FORMAT, "converter rejected format")
            else -> throw ImportException(ImportError.IO, "converter status $status")
        }
    }

    companion object {
        private const val STATUS_OK = 0
        private const val STATUS_TOO_LONG = 2
        private const val STATUS_INVALID_FORMAT = 4

        init {
            NativeLibrary.ensureLoaded()
        }

        fun open(
            sampleRate: Int,
            channels: Int,
            encoding: PcmEncoding,
            wavFile: File,
            peaksFile: File,
            skipStartFrames: Long = 0,
            dropEndFrames: Long = 0,
            maxOutputFrames: Long = ImportLimits.MAX_OUTPUT_FRAMES,
        ): ImportConverter {
            val converter = ImportConverter(nativeCreate(), channels * encoding.bytesPerSample)
            try {
                converter.check(
                    nativeOpen(
                        converter.handle, sampleRate, channels, encoding.nativeId,
                        wavFile.absolutePath, peaksFile.absolutePath,
                        skipStartFrames, dropEndFrames, maxOutputFrames,
                    ),
                )
            } catch (e: ImportException) {
                converter.abort()
                converter.close()
                throw e
            }
            return converter
        }

        @JvmStatic private external fun nativeCreate(): Long

        @JvmStatic private external fun nativeOpen(
            handle: Long, sampleRate: Int, channels: Int, format: Int, wavPath: String, peaksPath: String,
            skipStartFrames: Long, dropEndFrames: Long, maxOutputFrames: Long,
        ): Int

        @JvmStatic private external fun nativeWriteDirect(handle: Long, buffer: ByteBuffer, offset: Int, size: Int): Int
        @JvmStatic private external fun nativeWriteArray(handle: Long, array: ByteArray, offset: Int, size: Int): Int
        @JvmStatic private external fun nativeFinish(handle: Long): Int
        @JvmStatic private external fun nativeAbort(handle: Long)
        @JvmStatic private external fun nativeFramesWritten(handle: Long): Long
        @JvmStatic private external fun nativeIsLossless(handle: Long): Boolean
        @JvmStatic private external fun nativeDestroy(handle: Long)
    }
}
