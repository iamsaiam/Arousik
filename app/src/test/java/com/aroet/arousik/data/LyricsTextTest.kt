package com.aroet.arousik.data

import org.junit.Assert.*
import org.junit.Test

class LyricsTextTest {
    @Test fun timestampFormatsAndRepeatedLinesArePreserved() {
        val document = requireNotNull(LyricsText.parse("[0:01]First\n[00:02.5][00:04.050]Again\n[00:06:25]Last"))
        assertTrue(document.isSynced)
        assertEquals(listOf(1000L, 2500L, 4050L, 6250L), document.lines.map { it.timeMs })
    }

    @Test fun liveLineDoesNotAppearBeforeItsTimestampAndSupportsBackwardSeek() {
        val document = LyricsText.parse("[00:12.00]First\n[00:17.45]Second")
        assertEquals(-1, LyricsText.activeIndex(document, 11999))
        assertEquals(0, LyricsText.activeIndex(document, 12000))
        assertEquals(0, LyricsText.activeIndex(document, 17449))
        assertEquals(1, LyricsText.activeIndex(document, 17450))
        assertEquals(0, LyricsText.activeIndex(document, 13000))
        assertEquals(-1, LyricsText.activeIndex(document, 0))
    }

    @Test fun plainLyricsNeverReceiveFakeTimestamps() {
        val document = requireNotNull(LyricsText.parse("First line\nSecond line"))
        assertFalse(document.isSynced)
        assertTrue(document.lines.all { it.timeMs == -1L })
        assertEquals(-1, LyricsText.activeIndex(document, 60000))
    }

    @Test fun emptyTimedMarkersEndThePreviousVocalLine() {
        val document = requireNotNull(LyricsText.parse("[00:01]First\n[00:04]\n[00:15]Next"))
        assertEquals(1, LyricsText.activeIndex(document, 5000))
        assertTrue(document.lines[1].isInstrumental)
        assertEquals("Instrumental", document.lines[1].text)
    }

    @Test fun noInventedInterludeIsInsertedDuringALongLyricLine() {
        val document = requireNotNull(LyricsText.parse("[00:01]Long vocal\n[00:20]Next"))
        assertEquals(2, document.lines.size)
        assertEquals(0, LyricsText.activeIndex(document, 15000))
    }

    @Test fun musicNotesAreRemovedAndWordTimingTagsDoNotLeakIntoText() {
        val document = requireNotNull(LyricsText.parse("[00:01]🎵 Instrumental Intro 🎵\n[00:12]<00:12.00>Pal <00:12.50>pal"))
        assertEquals("Instrumental Intro", document.lines[0].text)
        assertEquals("Pal pal", document.lines[1].text)
        assertTrue(document.lines[0].isInstrumental)
    }

    @Test fun lrcMetadataIsNotShownAsLyricsAndOffsetIsApplied() {
        val document = requireNotNull(LyricsText.parse("[ti:Example]\n[ar:Artist]\n[offset:250]\n[00:01]Line"))
        assertEquals(1, document.lines.size)
        assertEquals(750L, document.lines.first().timeMs)
    }

    @Test fun malformedSecondsAreIgnored() {
        val document = requireNotNull(LyricsText.parse("[00:99.00]Invalid\n[00:01]Valid"))
        assertEquals(listOf("Valid"), document.lines.map { it.text })
    }

    @Test fun negativeOffsetDelaysLines() {
        val document = requireNotNull(LyricsText.parse("[offset:-400]\n[00:01]Line"))
        assertEquals(-1, LyricsText.activeIndex(document, 1399))
        assertEquals(0, LyricsText.activeIndex(document, 1400))
    }

    @Test fun unicodeLyricsCanBeRomanizedWithoutChangingTimestamps() {
        val original = requireNotNull(LyricsText.parse("[00:12]पल पल दिल के पास\n[00:15]तुम हो"))
        val romanized = LyricsText.romanize(original)
        assertTrue(romanized.romanized)
        assertTrue(romanized.isSynced)
        assertEquals(original.lines.map { it.timeMs }, romanized.lines.map { it.timeMs })
        assertFalse(romanized.lines.any { Regex("[\\u0900-\\u097F]").containsMatchIn(it.text) })
        assertTrue(LyricsText.hasLatinLyrics(romanized))
        assertEquals("pal pal dil ke paas", romanized.lines[0].text)
        assertEquals("tum ho", romanized.lines[1].text)
    }

    @Test fun anExistingRomanHindiVersionIsUnchanged() {
        val document = requireNotNull(LyricsText.parse("[00:12]Pal pal dil ke paas"))
        assertEquals(document, LyricsText.romanize(document))
    }

    @Test fun artistPrefixAndDownloadNoiseAreRemovedFromLookup() {
        val query = LyricsText.query("Arijit Singh - Pal Pal Dil Ke Paas (Official Video) 320kbps.mp3", "Arijit Singh", "Unknown Album", 250000)
        assertEquals("Pal Pal Dil Ke Paas", query.title)
        assertEquals("Arijit Singh", query.artist)
        assertEquals("", query.album)
    }

    @Test fun unknownArtistCanBeRecoveredFromAFileTitle() {
        val query = LyricsText.query("Arijit Singh - Humdard", "<unknown>", "", 260000)
        assertEquals("Humdard", query.title)
        assertEquals("Arijit Singh", query.artist)
    }

    @Test fun albumFilmQualifierDoesNotBlockAMatch() {
        val query = LyricsText.query("Humdard", "Arijit Singh", "Ek Villain", 260000)
        assertNotNull(LyricsText.candidateScore(query, "Humdard (From Ek Villain)", "Arijit Singh", 260.0, true))
    }

    @Test fun titleTrackAndFilmSuffixFromTheProviderStillMatch() {
        val query = LyricsQuery("Pal Pal Dil Ke Paas", "Arijit Singh", "", 255000)
        assertNotNull(LyricsText.candidateScore(query, "Pal Pal Dil Ke Paas - Title Track - From \"Pal Pal Dil Ke Paas\"", "Arijit Singh", 255.0, true))
    }

    @Test fun featuredArtistCreditDoesNotHideTheSpanishTrack() {
        val query = LyricsQuery("Despacito", "Luis Fonsi", "", 229000)
        assertNotNull(LyricsText.candidateScore(query, "Despacito (feat. Daddy Yankee)", "Luis Fonsi, Daddy Yankee", 229.0, true))
    }

    @Test fun differentArtistIsRejectedEvenForAnIdenticalSongTitle() {
        val query = LyricsQuery("Alone", "Alan Walker", "", 240000)
        assertNull(LyricsText.candidateScore(query, "Alone", "Unrelated Artist", 240.0, true))
    }

    @Test fun differentRecordingDurationCannotSupplySyncedLyrics() {
        val query = LyricsQuery("Humdard", "Arijit Singh", "", 260000)
        assertNull(LyricsText.candidateScore(query, "Humdard", "Arijit Singh", 300.0, true))
        assertNotNull(LyricsText.candidateScore(query, "Humdard", "Arijit Singh", 261.0, true))
        assertNull(LyricsText.candidateScore(query, "Humdard", "Arijit Singh", 265.0, true))
        assertNotNull(LyricsText.candidateScore(query, "Humdard", "Arijit Singh", 261.0, false))
        assertNull(LyricsText.candidateScore(query, "Humdard", "Arijit Singh", 265.0, false))
    }

    @Test fun remixCannotReplaceOriginalRecording() {
        val query = LyricsQuery("Humdard", "Arijit Singh", "", 260000)
        assertNull(LyricsText.candidateScore(query, "Humdard Remix", "Arijit Singh", 260.0, true))
    }

    @Test fun otherLanguagesKeepTheirOriginalScript() {
        for (text in listOf("বাংলা ভাষা", "اللغة العربية", "Español, corazón", "English words")) {
            val document = requireNotNull(LyricsText.parse("[00:01]$text"))
            assertEquals(text, LyricsText.romanize(document).lines.single().text)
            assertEquals(0, LyricsText.activeIndex(document, 1000))
        }
    }

    @Test fun scriptVariantsCanMatchTheSameHindiRecording() {
        val query = LyricsQuery("पल पल दिल के पास", "Arijit Singh", "", 240000)
        assertNotNull(LyricsText.candidateScore(query, "Pal Pal Dil Ke Paas", "Arijit Singh", 240.0, true))
    }

    @Test fun anUnknownArtistRequiresAnExactTitleAndCloseDuration() {
        val query = LyricsQuery("Humdard", "", "", 260000)
        assertNotNull(LyricsText.candidateScore(query, "Humdard", "Arijit Singh", 260.0, true))
        assertNull(LyricsText.candidateScore(query, "Hamdard", "Other singer", 260.0, true))
    }

    @Test fun wordTimingProgressHandlesStartEndAndBackwardSeek() {
        val line = LyricLine(
            timeMs = 1000L,
            text = "one two",
            endTimeMs = 3000L,
            words = listOf(
                LyricWord("one ", 1000L, 2000L, true, 0, 4),
                LyricWord("two", 2000L, 3000L, true, 4, 7)
            )
        )
        assertEquals(0f, LyricsText.wordProgress(line, 0, 999L))
        assertEquals(0f, LyricsText.wordProgress(line, 0, 1000L))
        assertEquals(0.5f, LyricsText.wordProgress(line, 0, 1500L))
        assertEquals(1f, LyricsText.wordProgress(line, 0, 2000L))
        assertEquals(0f, LyricsText.wordProgress(line, 1, 1999L))
        assertEquals(0.5f, LyricsText.wordProgress(line, 1, 2500L))
        assertEquals(0f, LyricsText.wordProgress(line, 1, 2100L, userOffsetMs = 100L))
    }

    @Test fun missingWordEndUsesNextRealStartOnlyForDisplay() {
        val line = LyricLine(1000L, "one two", words = listOf(
            LyricWord("one ", 1000L, startOffset = 0, endOffset = 4),
            LyricWord("two", 2000L, startOffset = 4, endOffset = 7)
        ))
        assertEquals(0.5f, LyricsText.wordProgress(line, 0, 1500L))
        assertFalse(line.words.first().hasExplicitEnd)
        assertEquals(1f, LyricsText.wordProgress(line, 0, 2000L))
    }

    @Test fun finalWordUsesNextRealLineTimestampAsDisplayBoundary() {
        val line = LyricLine(1000L, "last word", words = listOf(
            LyricWord("last ", 1000L, startOffset = 0, endOffset = 5),
            LyricWord("word", 1600L, startOffset = 5, endOffset = 9)
        ))
        assertEquals(0.5f, LyricsText.wordProgress(line, 1, 1800L, nextLineStartMs = 2000L))
        assertEquals(1f, LyricsText.wordProgress(line, 1, 2000L, nextLineStartMs = 2000L))
    }

    @Test fun userTimingOffsetMovesLyricActivationInDocumentedDirection() {
        val doc = LyricsText.parse("[00:02]Line")
        assertEquals(-1, LyricsText.activeIndex(doc, 2400L, userOffsetMs = 500L))
        assertEquals(0, LyricsText.activeIndex(doc, 2500L, userOffsetMs = 500L))
        assertEquals(0, LyricsText.activeIndex(doc, 1500L, userOffsetMs = -500L))
        assertEquals(-1, LyricsText.activeIndex(doc, 1499L, userOffsetMs = -500L))
    }

    @Test fun explicitOverlappingLyricsLinesCanBeActiveTogether() {
        val document = LyricsDocument(listOf(
            LyricLine(1000L, "First voice", endTimeMs = 5000L),
            LyricLine(3000L, "Second voice", endTimeMs = 6000L)
        ), isSynced = true)
        assertEquals(setOf(0, 1), LyricsText.activeIndices(document, 4000L))
        assertEquals(setOf(1), LyricsText.activeIndices(document, 5500L))
    }
}
