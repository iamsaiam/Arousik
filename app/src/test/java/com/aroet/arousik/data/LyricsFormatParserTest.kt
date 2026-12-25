package com.aroet.arousik.data

import org.junit.Assert.*
import org.junit.Test

class LyricsFormatParserTest {
    @Test fun parsesLyricsfileWordSyncAndKeepsUnicodeWhitespace() {
        val source = """version: "1.0"
metadata:
  title: "Synthetic"
  artist: "Arousik Test"
  album: "Demo"
  duration_ms: 4000
  language: bn
lines:
  - text: "হ্যালো বিশ্ব"
    start_ms: 500
    end_ms: 3000
    words:
      - text: "হ্যালো "
        start_ms: 500
      - text: "বিশ্ব"
        start_ms: 1500
        end_ms: 3000
plain: |
  হ্যালো বিশ্ব
  দ্বিতীয় লাইন
"""
        val doc = requireNotNull(LyricsfileParser.parse(source))
        assertEquals(LyricsMode.WORD_SYNC, doc.mode)
        assertEquals("হ্যালো ", doc.lines.single().words.first().text)
        assertEquals("হ্যালো বিশ্ব\nদ্বিতীয় লাইন\n", doc.plainText)
        assertEquals("bn", doc.identity.language)
    }

    @Test fun lyricsfilePlainAndInstrumentalModesWork() {
        val plain = """version: "1.0"
metadata:
  title: "Plain"
  artist: "Test"
plain: |
  First line
  Second line
"""
        val plainDoc = requireNotNull(LyricsfileParser.parse(plain))
        assertEquals(LyricsMode.PLAIN, plainDoc.mode)
        assertFalse(plainDoc.isSynced)
        assertEquals(listOf("First line", "Second line"), plainDoc.lines.map { it.text })
        val instrumental = """version: "1.0"
metadata:
  title: "Instrumental"
  artist: "Test"
  instrumental: true
"""
        assertEquals(LyricsMode.INSTRUMENTAL, requireNotNull(LyricsfileParser.parse(instrumental)).mode)
    }

    @Test fun rejectsUnknownVersionMalformedYamlAndDuplicateKeys() {
        assertNull(LyricsfileParser.parse("""version: "2.0"
metadata:
  title: "X"
  artist: "Y"
plain: no
"""))
        assertNull(LyricsfileParser.parse("""version: "1.0"
metadata:
  title: "X"
  title: "Duplicate"
  artist: "Y"
plain: no
"""))
        assertNull(LyricsfileParser.parse("version: [broken"))
    }

    @Test fun acceptsOverlappingLinesAndWordsButRejectsMalformedSegmentsToLineSync() {
        val source = """version: "1.0"
metadata:
  title: "Overlap"
  artist: "Test"
lines:
  - text: "One Two"
    start_ms: 100
    end_ms: 1800
    words:
      - text: "One "
        start_ms: 100
        end_ms: 1200
      - text: "Two"
        start_ms: 900
  - text: "Second voice"
    start_ms: 100
    end_ms: 2000
    words:
      - text: "wrong"
        start_ms: 100
"""
        val doc = requireNotNull(LyricsfileParser.parse(source))
        assertEquals(2, doc.lines.size)
        assertEquals(LyricsMode.WORD_SYNC, doc.mode)
        assertEquals(100L, doc.lines[0].words[0].startMs)
        assertFalse(doc.lines[0].words[1].hasExplicitEnd)
        assertTrue(doc.lines[1].words.isEmpty())
        assertTrue(doc.diagnostics.isNotEmpty())
    }

    @Test fun rejectsUnsafeTagsAndUnboundedInput() {
        val unsafe = """!!java/object:java.lang.Runtime {}
"""
        assertNull(LyricsfileParser.parse(unsafe))
        assertNull(LyricsfileParser.parse("x".repeat(1_000_001)))
    }

    @Test fun enhancedLrcRetainsWordTextAndRealWordTimes() {
        val doc = requireNotNull(LrcParser.parse("[00:01.00]<00:01.10>Hello <00:01.60>world"))
        assertEquals(LyricsMode.WORD_SYNC, doc.mode)
        assertEquals("Hello world", doc.lines.single().text)
        assertEquals(listOf("Hello ", "world"), doc.lines.single().words.map { it.text })
        assertEquals(1100L, doc.lines.single().words.first().startMs)
        assertEquals(1600L, doc.lines.single().words.last().startMs)
        assertFalse(doc.lines.single().words.first().hasExplicitEnd)
    }

    @Test fun standardLrcHandlesFractionsDuplicateTimesOffsetAndNativeScripts() {
        val doc = requireNotNull(LrcParser.parse("[ti:Example]\n[ar:Artist]\n[offset:250]\n[00:01.2]বাংলা\n[00:01.2]العربية\n[00:02.05]日本語"))
        assertEquals(listOf(950L, 950L, 1800L), doc.lines.map { it.timeMs })
        assertEquals(listOf("বাংলা", "العربية", "日本語"), doc.lines.map { it.text })
        assertEquals("Example", doc.identity.title)
    }

    @Test fun rejectsUnsafeTtmlAndParsesSecureTimedNestedSpans() {
        val xml = """<tt xmlns="http://www.w3.org/ns/ttml">
  <body><div><p begin="1s" end="3s">Say <span begin="0s"><span end="0.8s">hello </span></span><span begin="1s" dur="1s">world</span></p></div></body>
</tt>"""
        val doc = requireNotNull(TtmlParser.parse(xml))
        assertEquals(LyricsMode.WORD_SYNC, doc.mode)
        assertEquals(1000L, doc.lines.single().timeMs)
        assertEquals("hello ", doc.lines.single().words.first().text)
        val malicious = """<!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><tt><body><p>&e;</p></body></tt>"""
        assertNull(TtmlParser.parse(malicious))
    }

    @Test fun ttmlFormattingSpansDoNotBecomeFakeWordTiming() {
        val xml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1.5s"><span style="italic">plain formatting</span></p></div></body></tt>"""
        val doc = requireNotNull(TtmlParser.parse(xml))
        assertEquals(LyricsMode.LINE_SYNC, doc.mode)
        assertTrue(doc.lines.single().words.isEmpty())
        assertEquals(1500L, doc.lines.single().timeMs)
    }

    @Test fun ttmlMediaTimebaseAndDeclaredFrameRateAreAppliedAndSmpteIsRejected() {
        val media = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttp="http://www.w3.org/ns/ttml#parameter" ttp:timeBase="media" ttp:frameRate="25" ttp:frameRateMultiplier="2 1" ttp:subFrameRate="2"><body><div><p begin="00:00:01:12.1">Timed line</p></div></body></tt>"""
        assertEquals(1250L, requireNotNull(TtmlParser.parse(media)).lines.single().timeMs)
        val smpte = media.replace("timeBase=\"media\"", "timeBase=\"smpte\"")
        assertNull(TtmlParser.parse(smpte))
    }
}

