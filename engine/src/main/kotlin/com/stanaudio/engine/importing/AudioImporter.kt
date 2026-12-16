package com.stanaudio.engine.importing

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.storage.StorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.coroutineContext

/**
 * Decodes an MP3 / WAV / M4A file and converts it into the project format (TRD 5.2):
 * WAV 16-bit, 44.1 kHz, stereo, plus a `.peaks` waveform file.
 *
 * WAV files are parsed directly; everything else goes through MediaExtractor + MediaCodec.
 * Cancelling the calling coroutine stops the import and deletes the partial output.
 */
class AudioImporter(private val context: Context) {

    data class Result(val frames: Long, val lossless: Boolean)

    /**
     * @param onProgress called with 0..1 while decoding (on the IO thread)
     * @throws ImportException with the reason if the file cannot be imported
     */
    suspend fun import(uri: Uri, wavFile: File, peaksFile: File, onProgress: (Float) -> Unit = {}): Result =
        withContext(Dispatchers.IO) {
            val header = ByteArray(12)
            val headerSize = openInput(uri).use { it.readFully(header) }
            try {
                if (headerSize == 12 && WavParser.isWav(header)) {
                    importWav(uri, wavFile, peaksFile, onProgress)
                } else {
                    val isMp4 = headerSize >= 8 && String(header, 4, 4, Charsets.ISO_8859_1) == "ftyp"
                    importWithMediaCodec(uri, isMp4, wavFile, peaksFile, onProgress)
                }
            } catch (e: Throwable) {
                wavFile.delete()
                peaksFile.delete()
                throw e
            }
        }

    private suspend fun importWav(uri: Uri, wavFile: File, peaksFile: File, onProgress: (Float) -> Unit): Result {
        openInput(uri).use { input ->
            val info = WavParser.parse(input)
            checkDurationAndSpace(info.durationUs, wavFile)
            ImportConverter.open(info.sampleRate, info.channels, info.encoding, wavFile, peaksFile).use { converter ->
                try {
                    val buffer = ByteArray(BUFFER_BYTES)
                    var remaining = if (info.dataSize >= 0) info.dataSize else Long.MAX_VALUE
                    var done = 0L
                    while (remaining > 0) {
                        coroutineContext.ensureActive()
                        val r = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (r < 0) break // truncated or streamed file: take what is there
                        converter.write(buffer, 0, r)
                        remaining -= r
                        done += r
                        if (info.dataSize > 0) onProgress(done.toFloat() / info.dataSize)
                    }
                    val result = converter.finish()
                    if (result.frames == 0L) throw ImportException(ImportError.CORRUPT, "no audio data")
                    onProgress(1f)
                    return Result(result.frames, result.lossless)
                } catch (e: Throwable) {
                    converter.abort()
                    throw e
                }
            }
        }
    }

    private suspend fun importWithMediaCodec(
        uri: Uri,
        isMp4: Boolean,
        wavFile: File,
        peaksFile: File,
        onProgress: (Float) -> Unit,
    ): Result {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var converter: ImportConverter? = null
        try {
            try {
                extractor.setDataSource(context, uri, null)
            } catch (e: IOException) {
                throw ImportException(ImportError.UNSUPPORTED_FORMAT, "extractor: ${e.message}", e)
            }
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw ImportException(ImportError.UNSUPPORTED_FORMAT, "no audio track")
            extractor.selectTrack(track)
            val inputFormat = extractor.getTrackFormat(track)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            val durationUs = inputFormat.longOrDefault(MediaFormat.KEY_DURATION, -1)
            checkDurationAndSpace(durationUs, wavFile)
            // Gapless: remove the encoder delay and padding ourselves, the same way on every Android
            // version. Platform decoders trim only when the extractor reports them, which differs between
            // versions (e.g. M4A on API 26 reports nothing), so switch platform trimming off.
            val mp4Gapless = if (isMp4) readMp4Gapless(uri) else null
            val reportedDelay = inputFormat.intOrDefault(KEY_ENCODER_DELAY, 0).toLong()
            val reportedPadding = inputFormat.intOrDefault(KEY_ENCODER_PADDING, 0).toLong()
            inputFormat.setInteger(KEY_ENCODER_DELAY, 0)
            inputFormat.setInteger(KEY_ENCODER_PADDING, 0)

            codec = try {
                MediaCodec.createDecoderByType(mime).apply {
                    configure(inputFormat, null, null, 0)
                    start()
                }
            } catch (e: Exception) {
                throw ImportException(ImportError.UNSUPPORTED_FORMAT, "no decoder for $mime", e)
            }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var sourceBytes = 0L // decoded bytes passed on so far (including the skipped delay)
            var limitBytes = Long.MAX_VALUE
            fun open(format: MediaFormat): ImportConverter {
                val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val (delay, padding) = if (mp4Gapless != null) {
                    mp4Gapless.delayFrames(rate) to 0L
                } else {
                    reportedDelay to reportedPadding
                }
                val c = openConverter(format, wavFile, peaksFile, delay, padding)
                if (mp4Gapless != null) {
                    limitBytes = (mp4Gapless.delayFrames(rate) + mp4Gapless.durationFrames(rate)) * c.frameBytes
                }
                return c
            }
            decode@ while (true) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (converter == null) converter = open(codec.outputFormat)
                    }
                    out >= 0 -> {
                        val buffer = codec.getOutputBuffer(out)
                        if (info.size > 0 && buffer != null) {
                            val conv = converter ?: open(codec.outputFormat).also { converter = it }
                            val size = minOf(info.size.toLong(), limitBytes - sourceBytes).toInt()
                            conv.write(buffer, info.offset, size)
                            sourceBytes += size
                            if (durationUs > 0) onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                        }
                        codec.releaseOutputBuffer(out, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break@decode
                        if (sourceBytes >= limitBytes) break@decode // the rest is encoder padding
                    }
                }
            }
            val conv = converter ?: throw ImportException(ImportError.CORRUPT, "decoder produced no audio")
            val result = conv.finish()
            if (result.frames == 0L) throw ImportException(ImportError.CORRUPT, "no audio data")
            onProgress(1f)
            return Result(result.frames, result.lossless)
        } catch (e: MediaCodec.CodecException) {
            converter?.abort()
            throw ImportException(ImportError.CORRUPT, "decoder error: ${e.diagnosticInfo}", e)
        } catch (e: IllegalStateException) {
            converter?.abort()
            throw ImportException(ImportError.CORRUPT, "decoder error: ${e.message}", e)
        } catch (e: Throwable) {
            converter?.abort()
            throw e
        } finally {
            converter?.close()
            try {
                codec?.stop()
            } catch (_: IllegalStateException) {
                // already stopped or in error state
            }
            codec?.release()
            extractor.release()
        }
    }

    private fun openConverter(
        format: MediaFormat,
        wavFile: File,
        peaksFile: File,
        delayFrames: Long,
        paddingFrames: Long,
    ): ImportConverter {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val encoding = when (format.intOrDefault(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)) {
            AudioFormat.ENCODING_PCM_16BIT -> PcmEncoding.S16
            AudioFormat.ENCODING_PCM_FLOAT -> PcmEncoding.F32
            AudioFormat.ENCODING_PCM_8BIT -> PcmEncoding.U8
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> PcmEncoding.S24
            AudioFormat.ENCODING_PCM_32BIT -> PcmEncoding.S32
            else -> throw ImportException(ImportError.UNSUPPORTED_FORMAT, "decoder PCM encoding")
        }
        return ImportConverter.open(rate, channels, encoding, wavFile, peaksFile, delayFrames, paddingFrames)
    }

    private fun checkDurationAndSpace(durationUs: Long, wavFile: File) {
        if (durationUs > ImportLimits.MAX_DURATION_US) throw ImportException(ImportError.TOO_LONG)
        if (durationUs > 0) {
            val dir = wavFile.absoluteFile.parentFile ?: return
            if (availableBytes(dir) < ImportLimits.requiredBytes(durationUs)) {
                throw ImportException(ImportError.NOT_ENOUGH_SPACE)
            }
        }
    }

    private fun readMp4Gapless(uri: Uri): Mp4GaplessInfo? = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { Mp4GaplessInfo.read(it) }
        }
    } catch (e: Exception) {
        null // not seekable or not readable: import without gapless trimming
    }

    /** Free space including cached data the system can clear for us. */
    private fun availableBytes(dir: File): Long = try {
        val storage = context.getSystemService(StorageManager::class.java)
        storage.getAllocatableBytes(storage.getUuidForPath(dir))
    } catch (e: IOException) {
        dir.usableSpace
    }

    private fun openInput(uri: Uri): InputStream = try {
        context.contentResolver.openInputStream(uri) ?: throw ImportException(ImportError.IO, "cannot open $uri")
    } catch (e: FileNotFoundException) {
        throw ImportException(ImportError.IO, "cannot open $uri", e)
    } catch (e: SecurityException) {
        throw ImportException(ImportError.IO, "no permission for $uri", e)
    }

    private fun InputStream.readFully(target: ByteArray): Int {
        var read = 0
        while (read < target.size) {
            val r = read(target, read, target.size - read)
            if (r < 0) break
            read += r
        }
        return read
    }

    private fun MediaFormat.intOrDefault(key: String, default: Int) =
        if (containsKey(key)) getInteger(key) else default

    private fun MediaFormat.longOrDefault(key: String, default: Long) =
        if (containsKey(key)) getLong(key) else default

    private companion object {
        const val BUFFER_BYTES = 64 * 1024
        const val TIMEOUT_US = 10_000L

        // MediaFormat.KEY_ENCODER_DELAY / KEY_ENCODER_PADDING are API 30 constants;
        // extractors and decoders use the same keys on older versions too.
        const val KEY_ENCODER_DELAY = "encoder-delay"
        const val KEY_ENCODER_PADDING = "encoder-padding"
    }
}
