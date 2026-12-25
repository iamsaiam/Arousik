package com.aroet.arousik.data

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Id3LyricsParserTest {
    @Test fun readsTagBodyAfterHeaderWithoutOverrunningTheBufferOrReadingAudio() {
        // Matches the tag size that failed on the physical device. No embedded
        // lyrics is normal: the caller must be able to continue to online lookup.
        val bytes = tag(3, frame("APIC", ByteArray(42_902)))
        assertEquals(42_922, bytes.size)
        val audio = byteArrayOf(0xff.toByte(), 0xfb.toByte(), 1, 2)
        val input = ByteArrayInputStream(bytes + audio)
        val read = requireNotNull(Id3LyricsParser.readTag(input))
        assertArrayEquals(bytes, read)
        assertNull(Id3LyricsParser.parse(read))
        assertEquals(audio.size, input.available())
        assertEquals(0xff, input.read())
    }

    @Test fun readsEmbeddedLyricsWhenTheStreamReturnsPartialReads() {
        val payload = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "বাংলা lyric".toByteArray()
        val bytes = tag(3, frame("USLT", payload))
        val input = object : ByteArrayInputStream(bytes) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                super.read(buffer, offset, minOf(length, 3))
        }
        assertEquals("বাংলা lyric", Id3LyricsParser.parse(requireNotNull(Id3LyricsParser.readTag(input))))
    }

    @Test fun rejectsTruncatedInvalidAndOversizedTagStreams() {
        val bytes = tag(3, frame("TIT2", byteArrayOf(3) + "Demo".toByteArray()))
        assertNull(Id3LyricsParser.readTag(ByteArrayInputStream(bytes.copyOf(9))))
        assertNull(Id3LyricsParser.readTag(ByteArrayInputStream(bytes.copyOf(bytes.size - 1))))
        assertNull(Id3LyricsParser.readTag(ByteArrayInputStream(ByteArray(20))))
        assertNull(Id3LyricsParser.readTag(ByteArrayInputStream(bytes.copyOf().apply { this[6] = 0x80.toByte() })))
        val oversized = bytes.copyOf(10).apply {
            synchsafe(Id3LyricsParser.MAX_TAG_BYTES + 1).copyInto(this, 6)
        }
        assertNull(Id3LyricsParser.readTag(ByteArrayInputStream(oversized)))
    }

    @Test fun readsUtf8UsltFromId3v23AndIgnoresNonLyricsFrames() {
        val payload = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "বাংলা lyric".toByteArray()
        val tag = tag(version = 3, frames = frame("TIT2", byteArrayOf(3) + "Demo".toByteArray()) + frame("USLT", payload))

        assertEquals("বাংলা lyric", Id3LyricsParser.parse(tag))
    }

    @Test fun readsBomEncodedUtf16LyricsFromId3v24() {
        val payload = byteArrayOf(1) + "eng".toByteArray() + byteArrayOf(0, 0) + "مرحبا بالعالم".toByteArray(Charsets.UTF_16)
        val tag = tag(version = 4, frames = frame("USLT", payload, synchsafeFrameSize = true))

        assertEquals("مرحبا بالعالم", Id3LyricsParser.parse(tag))
    }

    @Test fun readsMillisecondSyltWordTimesWithoutInventingWordTiming() {
        val payload = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1, 0) +
            timedText("Hello", 1_000) + timedText("world!", 1_500) + timedText("again", 2_300)
        val tag = tag(version = 3, frames = frame("SYLT", payload))

        val document = requireNotNull(Id3LyricsParser.parseSynchronized(tag))
        assertEquals(LyricsMode.WORD_SYNC, document.mode)
        assertEquals(listOf("Hello world!", "again"), document.lines.map { it.text })
        assertEquals(listOf(1_000L, 1_500L), document.lines.first().words.map { it.startMs })
        assertEquals(1_500L, document.lines.first().words.first().endMs)
    }

    @Test fun keepsPhraseTimedSyltAtLineSyncAndRejectsMpegFrameClock() {
        val phrase = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1, 0) +
            timedText("Hello sweet world", 1_000) + timedText("Next line", 2_000)
        val lineDocument = requireNotNull(Id3LyricsParser.parseSynchronized(tag(3, frame("SYLT", phrase))))
        assertEquals(LyricsMode.LINE_SYNC, lineDocument.mode)
        assertTrue(lineDocument.lines.all { it.words.isEmpty() })

        val mpegClock = phrase.copyOf().apply { this[4] = 1 }
        assertNull(Id3LyricsParser.parseSynchronized(tag(3, frame("SYLT", mpegClock))))
    }

    @Test fun rejectsMalformedOversizedAndUnsynchronizedTags() {
        assertNull(Id3LyricsParser.parse(byteArrayOf(1, 2, 3)))
        val tooLarge = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 4, 0, 0, 0)
        assertNull(Id3LyricsParser.parse(tooLarge))
        val unsynchronized = tag(version = 3, frames = frame("USLT", byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "text".toByteArray()))
        unsynchronized[5] = 0x80.toByte()
        assertNull(Id3LyricsParser.parse(unsynchronized))
    }

    private fun tag(version: Int, frames: ByteArray): ByteArray {
        val size = synchsafe(frames.size)
        return byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), version.toByte(), 0, 0) + size + frames
    }

    private fun frame(id: String, payload: ByteArray, synchsafeFrameSize: Boolean = false): ByteArray {
        val size = if (synchsafeFrameSize) synchsafe(payload.size) else byteArrayOf(
            0, 0, (payload.size ushr 8).toByte(), payload.size.toByte()
        )
        return id.toByteArray() + size + byteArrayOf(0, 0) + payload
    }

    private fun timedText(text: String, timeMs: Int): ByteArray = text.toByteArray() + byteArrayOf(0) + byteArrayOf(
        (timeMs ushr 24).toByte(), (timeMs ushr 16).toByte(), (timeMs ushr 8).toByte(), timeMs.toByte()
    )

    private fun synchsafe(value: Int) = byteArrayOf(
        ((value ushr 21) and 0x7f).toByte(), ((value ushr 14) and 0x7f).toByte(),
        ((value ushr 7) and 0x7f).toByte(), (value and 0x7f).toByte()
    )
}
