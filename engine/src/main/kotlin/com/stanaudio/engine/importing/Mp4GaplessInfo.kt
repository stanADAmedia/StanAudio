package com.stanaudio.engine.importing

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel

/**
 * Gapless information of the first audio track of an MP4/M4A file, read from its edit list
 * (`moov/trak/edts/elst`): the encoder delay ("priming") to skip and the duration of real audio after it.
 * Everything the decoder outputs after that duration is encoder padding.
 *
 * Values are in seconds so they can be converted with the decoder's actual output rate
 * (HE-AAC doubles the rate of the media timescale).
 */
data class Mp4GaplessInfo(val delaySeconds: Double, val durationSeconds: Double) {

    fun delayFrames(sampleRate: Int): Long = Math.round(delaySeconds * sampleRate)
    fun durationFrames(sampleRate: Int): Long = Math.round(durationSeconds * sampleRate)

    companion object {
        private const val MAX_BOX_BYTES = 64L * 1024 * 1024

        /** Returns null when the file is not MP4 or has no usable edit list for its audio track. */
        fun read(channel: SeekableByteChannel): Mp4GaplessInfo? = try {
            parse(channel)
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        }

        private class TrackInfo {
            var isAudio = false
            var mediaTimescale = 0L
            var mediaTime = -1L // first edit's media_time
            var segmentDuration = -1L // first edit's duration, movie timescale
            var editCount = 0
        }

        /** Like [read] but lets parse errors through (for tests). */
        internal fun parse(channel: SeekableByteChannel): Mp4GaplessInfo? {
            val size = channel.size()
            var pos = 0L
            while (pos + 8 <= size) {
                val (type, boxSize, headerSize) = readHeader(channel, pos, size) ?: return null
                if (pos == 0L && type != "ftyp") return null
                if (type == "moov") return parseMoov(read(channel, pos + headerSize, boxSize - headerSize))
                pos += boxSize
            }
            return null
        }

        private fun parseMoov(moov: ByteBuffer): Mp4GaplessInfo? {
            var movieTimescale = 0L
            val tracks = mutableListOf<TrackInfo>()
            forEachBox(moov) { type, body ->
                when (type) {
                    "mvhd" -> movieTimescale = parseTimescale(body)
                    "trak" -> tracks += TrackInfo().also { parseTrak(body, it) }
                }
            }
            val audio = tracks.firstOrNull { it.isAudio } ?: return null
            if (movieTimescale <= 0 || audio.mediaTimescale <= 0 || audio.mediaTime < 0 ||
                audio.editCount != 1 || audio.segmentDuration <= 0
            ) {
                return null
            }
            val delay = audio.mediaTime.toDouble() / audio.mediaTimescale
            val duration = audio.segmentDuration.toDouble() / movieTimescale
            if (delay > 1.0) return null // implausible: ignore
            return Mp4GaplessInfo(delay, duration)
        }

        private fun parseTrak(trak: ByteBuffer, track: TrackInfo) {
            forEachBox(trak) { type, body ->
                when (type) {
                    "edts" -> forEachBox(body) { t, b -> if (t == "elst") parseElst(b, track) }
                    "mdia" -> parseMdia(body, track)
                }
            }
        }

        private fun parseMdia(mdia: ByteBuffer, track: TrackInfo) {
            forEachBox(mdia) { type, body ->
                when (type) {
                    "mdhd" -> track.mediaTimescale = parseTimescale(body)
                    "hdlr" -> track.isAudio = body.remaining() >= 12 && fourcc(body, 8) == "soun"
                }
            }
        }

        /** mvhd / mdhd: version(1) flags(3) then times; timescale follows creation/modification times. */
        private fun parseTimescale(body: ByteBuffer): Long {
            val version = body.get(0).toInt()
            val offset = if (version == 1) 4 + 16 else 4 + 8
            return body.getInt(offset).toLong() and 0xFFFFFFFFL
        }

        private fun parseElst(body: ByteBuffer, track: TrackInfo) {
            val version = body.get(0).toInt()
            val count = body.getInt(4)
            // A leading empty edit (media_time = -1) only delays the track; we do not support that.
            track.editCount = count
            if (count < 1) return
            if (version == 1) {
                track.segmentDuration = body.getLong(8)
                track.mediaTime = body.getLong(16)
            } else {
                track.segmentDuration = body.getInt(8).toLong() and 0xFFFFFFFFL
                track.mediaTime = body.getInt(12).toLong()
            }
        }


        private inline fun forEachBox(container: ByteBuffer, action: (String, ByteBuffer) -> Unit) {
            var pos = 0
            while (pos + 8 <= container.limit()) {
                var size = container.getInt(pos).toLong() and 0xFFFFFFFFL
                val type = fourcc(container, pos + 4)
                var header = 8
                if (size == 1L) {
                    size = container.getLong(pos + 8)
                    header = 16
                } else if (size == 0L) {
                    size = (container.limit() - pos).toLong()
                }
                if (size < header || pos + size > container.limit()) return
                val body = container.duplicate().order(ByteOrder.BIG_ENDIAN)
                body.position(pos + header)
                body.limit((pos + size).toInt())
                action(type, body.slice().order(ByteOrder.BIG_ENDIAN))
                pos += size.toInt()
            }
        }

        private fun fourcc(buffer: ByteBuffer, at: Int): String =
            String(ByteArray(4) { buffer.get(at + it) }, Charsets.ISO_8859_1)

        private fun readHeader(channel: SeekableByteChannel, pos: Long, fileSize: Long): Triple<String, Long, Int>? {
            val head = read(channel, pos, 16.coerceAtMost((fileSize - pos).toInt()).toLong())
            if (head.limit() < 8) return null
            var size = head.getInt(0).toLong() and 0xFFFFFFFFL
            val type = fourcc(head, 4)
            var header = 8
            if (size == 1L && head.limit() >= 16) {
                size = head.getLong(8)
                header = 16
            } else if (size == 0L) {
                size = fileSize - pos
            }
            if (size < header) return null
            return Triple(type, size, header)
        }

        private fun read(channel: SeekableByteChannel, pos: Long, length: Long): ByteBuffer {
            if (length < 0 || length > MAX_BOX_BYTES) throw IOException("box too large")
            val buffer = ByteBuffer.allocate(length.toInt()).order(ByteOrder.BIG_ENDIAN)
            channel.position(pos)
            while (buffer.hasRemaining()) {
                if (channel.read(buffer) < 0) throw IOException("truncated")
            }
            buffer.flip()
            return buffer
        }
    }
}
