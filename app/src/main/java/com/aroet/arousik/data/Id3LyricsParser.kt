package com.aroet.arousik.data

import java.io.InputStream
import java.nio.charset.Charset

/** Reads bounded plain and millisecond-timed lyrics payloads from ID3v2 tags. */
object Id3LyricsParser {
    const val MAX_TAG_BYTES = 8 * 1024 * 1024
    private const val MAX_FRAMES = 4096
    private const val MAX_SEGMENTS = 20_000

    data class Content(val plainText: String?, val synchronized: LyricsDocument?)
    private data class TimedSegment(val timeMs: Long, val text: String)

    /** Reads exactly one bounded ID3 tag, leaving the audio payload in the stream. */
    fun readTag(input: InputStream): ByteArray? {
        val header = ByteArray(10)
        if (!readRemaining(input, header)) return null
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() ||
            header[2] != '3'.code.toByte() || (header[3].toInt() and 0xff) !in 2..4) return null
        val bodySize = synchsafe(header, 6) ?: return null
        if (bodySize !in 1..MAX_TAG_BYTES) return null
        val tag = header.copyOf(10 + bodySize)
        // Only the bytes after the copied header remain to be read.
        return tag.takeIf { readRemaining(input, it, offset = header.size) }
    }

    private fun readRemaining(input: InputStream, buffer: ByteArray, offset: Int = 0): Boolean {
        var position = offset
        while (position < buffer.size) {
            val count = input.read(buffer, position, buffer.size - position)
            if (count < 0) return false
            if (count == 0) {
                val next = input.read()
                if (next < 0) return false
                buffer[position++] = next.toByte()
            } else {
                position += count
            }
        }
        return true
    }

    fun parse(tag: ByteArray): String? = content(tag)?.plainText

    fun parseSynchronized(tag: ByteArray): LyricsDocument? = content(tag)?.synchronized

    private fun content(tag: ByteArray): Content? {
        if (tag.size < 10 || tag[0] != 'I'.code.toByte() || tag[1] != 'D'.code.toByte() || tag[2] != '3'.code.toByte()) return null
        val version = tag[3].toInt() and 0xff
        if (version !in 2..4) return null
        val flags = tag[5].toInt() and 0xff
        // Tag-wide unsynchronization changes frame offsets. Fail closed instead of guessing.
        if (flags and 0x80 != 0) return null
        val bodySize = synchsafe(tag, 6) ?: return null
        if (bodySize > MAX_TAG_BYTES || 10L + bodySize > tag.size) return null
        var end = 10 + bodySize
        if (version == 4 && flags and 0x10 != 0) end = (end - 10).coerceAtLeast(10)
        var offset = 10

        if (flags and 0x40 != 0) {
            val extendedSize = when (version) {
                3 -> if (offset + 4 <= end) uint32(tag, offset)?.toInt() else null
                4 -> synchsafe(tag, offset)
                else -> null
            } ?: return null
            val bytesToSkip = if (version == 3) 4L + extendedSize else extendedSize.toLong()
            if (bytesToSkip < 4 || offset + bytesToSkip > end) return null
            offset += bytesToSkip.toInt()
        }

        var seen = 0
        var plainText: String? = null
        var synchronized: LyricsDocument? = null
        while (offset < end && seen++ < MAX_FRAMES) {
            val headerSize = if (version == 2) 6 else 10
            if (offset + headerSize > end) break
            val idLength = if (version == 2) 3 else 4
            val frameId = ascii(tag, offset, idLength)
            if (frameId.all { it == '\u0000' }) break
            if (frameId.any { !it.isLetterOrDigit() }) return null
            val frameSize = when (version) {
                2 -> uint24(tag, offset + 3)
                3 -> uint32(tag, offset + 4)?.toInt()
                else -> synchsafe(tag, offset + 4)
            } ?: return null
            if (frameSize < 0 || offset.toLong() + headerSize + frameSize > end) return null
            val frameFlags = if (version == 2) 0 else ((tag[offset + 8].toInt() and 0xff) shl 8) or (tag[offset + 9].toInt() and 0xff)
            val payloadStart = offset + headerSize
            val payloadEnd = payloadStart + frameSize
            offset = payloadEnd
            val isPlainLyrics = frameId == "USLT" || frameId == "ULT"
            val isSynchronizedLyrics = frameId == "SYLT" || frameId == "SLT"
            if ((!isPlainLyrics && !isSynchronizedLyrics) || frameSize < 5) continue
            if (isCompressedOrEncrypted(version, frameFlags)) continue
            if (version == 4 && frameFlags and 0x0002 != 0) continue // Per-frame unsynchronization.

            var contentStart = payloadStart
            if (version == 3 && frameFlags and 0x0020 != 0) contentStart++ // Group identifier.
            if (version == 4) {
                if (frameFlags and 0x0040 != 0) contentStart++ // Group identifier.
                if (frameFlags and 0x0001 != 0) contentStart += 4 // Data length indicator.
            }
            val prefixLength = if (isSynchronizedLyrics) 6 else 4
            if (contentStart + prefixLength > payloadEnd) continue
            val encoding = tag[contentStart].toInt() and 0xff
            val charset = charsetFor(encoding) ?: continue
            val descriptionStart = contentStart + prefixLength
            val descriptionEnd = terminator(tag, descriptionStart, payloadEnd, encoding) ?: continue
            val lyricsStart = descriptionEnd + terminatorWidth(encoding)
            if (lyricsStart > payloadEnd) continue
            if (isPlainLyrics) {
                val value = decode(tag, lyricsStart, payloadEnd, charset)
                    .trim('\u0000', '\uFEFF')
                    .trim()
                if (value.isNotBlank() && plainText == null) plainText = value
            } else {
                val timestampFormat = tag[contentStart + 4].toInt() and 0xff
                if (timestampFormat == 2 && synchronized == null) {
                    val segments = parseTimedSegments(tag, lyricsStart, payloadEnd, encoding, charset)
                    synchronized = buildSynchronizedDocument(segments)
                }
            }
        }
        return Content(plainText, synchronized)
    }

    private fun parseTimedSegments(
        bytes: ByteArray,
        start: Int,
        end: Int,
        encoding: Int,
        charset: Charset
    ): List<TimedSegment> {
        val result = mutableListOf<TimedSegment>()
        var offset = start
        while (offset < end && result.size < MAX_SEGMENTS) {
            val textEnd = terminator(bytes, offset, end, encoding) ?: break
            val timestampOffset = textEnd + terminatorWidth(encoding)
            if (timestampOffset + 4 > end) break
            val timestamp = uint32(bytes, timestampOffset) ?: break
            val text = decode(bytes, offset, textEnd, charset).trim('\u0000', '\uFEFF').trim()
            if (text.isNotBlank()) result.add(TimedSegment(timestamp, LyricsText.cleanLine(text)))
            offset = timestampOffset + 4
        }
        return result
    }

    private fun buildSynchronizedDocument(segments: List<TimedSegment>): LyricsDocument? {
        val ordered = segments.sortedBy { it.timeMs }.take(MAX_SEGMENTS)
        if (ordered.isEmpty()) return null

        val isWordTimed = ordered.all { segment ->
            segment.text.isNotBlank() && !segment.text.any(Char::isWhitespace)
        }
        val lines = if (isWordTimed) {
            val groups = mutableListOf<List<TimedSegment>>()
            var current = mutableListOf<TimedSegment>()
            for (segment in ordered) {
                current.add(segment)
                val endsPhrase = segment.text.lastOrNull() in setOf('.', '!', '?', '।', '۔', '؟')
                if (current.size >= 8 || endsPhrase) {
                    groups.add(current)
                    current = mutableListOf()
                }
            }
            if (current.isNotEmpty()) groups.add(current)
            groups.mapIndexed { lineIndex, group ->
                val text = group.joinToString(" ") { it.text }
                var charOffset = 0
                val words = group.mapIndexed { index, segment ->
                    if (index > 0) charOffset++
                    val start = charOffset
                    charOffset += segment.text.length
                    LyricWord(
                        text = segment.text,
                        startMs = segment.timeMs,
                        endMs = group.getOrNull(index + 1)?.timeMs,
                        hasExplicitEnd = false,
                        startOffset = start,
                        endOffset = charOffset
                    )
                }
                LyricLine(
                    timeMs = group.first().timeMs,
                    text = text,
                    endTimeMs = groups.getOrNull(lineIndex + 1)?.firstOrNull()?.timeMs,
                    words = words,
                    stableId = "id3-sylt-$lineIndex-${group.first().timeMs}"
                )
            }
        } else {
            ordered.mapIndexed { index, segment ->
                LyricLine(
                    timeMs = segment.timeMs,
                    text = segment.text,
                    stableId = "id3-sylt-$index-${segment.timeMs}"
                )
            }
        }
        val plain = lines.joinToString("\n") { it.text }
        return LyricsDocument(
            lines = lines,
            isSynced = true,
            source = "Embedded ID3 lyrics",
            format = "id3-sylt",
            plainText = plain
        )
    }

    private fun isCompressedOrEncrypted(version: Int, flags: Int): Boolean = when (version) {
        3 -> flags and (0x0080 or 0x0040) != 0
        4 -> flags and (0x0008 or 0x0004) != 0
        else -> false
    }

    private fun charsetFor(encoding: Int): Charset? = when (encoding) {
        0 -> Charsets.ISO_8859_1
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> null
    }

    private fun terminatorWidth(encoding: Int) = if (encoding == 1 || encoding == 2) 2 else 1

    private fun terminator(bytes: ByteArray, start: Int, end: Int, encoding: Int): Int? {
        if (encoding == 1 || encoding == 2) {
            var index = start
            while (index + 1 < end) {
                if (bytes[index] == 0.toByte() && bytes[index + 1] == 0.toByte()) return index
                index += 2
            }
        } else {
            for (index in start until end) if (bytes[index] == 0.toByte()) return index
        }
        return null
    }

    private fun decode(bytes: ByteArray, start: Int, end: Int, charset: Charset): String =
        String(bytes, start, end - start, charset)

    private fun ascii(bytes: ByteArray, start: Int, count: Int): String =
        String(bytes, start, count, Charsets.US_ASCII)

    private fun synchsafe(bytes: ByteArray, offset: Int): Int? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        val a = bytes[offset].toInt() and 0xff
        val b = bytes[offset + 1].toInt() and 0xff
        val c = bytes[offset + 2].toInt() and 0xff
        val d = bytes[offset + 3].toInt() and 0xff
        if ((a or b or c or d) and 0x80 != 0) return null
        return (a shl 21) or (b shl 14) or (c shl 7) or d
    }

    private fun uint24(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xff) shl 16) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            (bytes[offset + 2].toInt() and 0xff)

    private fun uint32(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        val value = ((bytes[offset].toLong() and 0xff) shl 24) or
            ((bytes[offset + 1].toLong() and 0xff) shl 16) or
            ((bytes[offset + 2].toLong() and 0xff) shl 8) or
            (bytes[offset + 3].toLong() and 0xff)
        return value.takeIf { it <= Int.MAX_VALUE }
    }
}
