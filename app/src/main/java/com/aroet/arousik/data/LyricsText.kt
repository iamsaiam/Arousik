package com.aroet.arousik.data

import com.ibm.icu.text.Transliterator
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long? = null,
    val hasExplicitEnd: Boolean = endMs != null,
    val startOffset: Int = -1,
    val endOffset: Int = -1
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val isInstrumental: Boolean = false,
    val endTimeMs: Long? = null,
    val words: List<LyricWord> = emptyList(),
    val stableId: String = ""
)

enum class LyricsMode { WORD_SYNC, LINE_SYNC, PLAIN, INSTRUMENTAL, UNAVAILABLE }
enum class LyricsIssue { NO_NETWORK, RATE_LIMITED, PROVIDER_UNAVAILABLE, PARSE_FAILED, NOT_FOUND, POLICY_UNAVAILABLE }

data class LyricsIdentity(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val isrc: String = "",
    val language: String = ""
)

data class LyricsDocument(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val isInstrumental: Boolean = false,
    val romanized: Boolean = false,
    val source: String = "LRCLIB",
    val copyright: String = "",
    val sourceUrl: String = "",
    val trackingPixelUrl: String = "",
    val cacheAllowed: Boolean = true,
    val allowRomanization: Boolean = true,
    val plainText: String = "",
    val identity: LyricsIdentity = LyricsIdentity(),
    val sourceId: String = "",
    val sourceProvider: String = "",
    val format: String = "",
    val formatVersion: String = "",
    val matchConfidence: Double = 0.0,
    val timingOffsetMs: Long = 0L,
    val diagnostics: List<String> = emptyList()
) {
    val isWordSynced: Boolean get() = lines.any { it.words.isNotEmpty() }
    val mode: LyricsMode get() = when {
        isInstrumental -> LyricsMode.INSTRUMENTAL
        isWordSynced -> LyricsMode.WORD_SYNC
        isSynced -> LyricsMode.LINE_SYNC
        lines.isNotEmpty() || plainText.isNotBlank() -> LyricsMode.PLAIN
        else -> LyricsMode.UNAVAILABLE
    }
}

enum class LyricsStatus {
    LOADING, READY, NOT_FOUND, ERROR, NO_NETWORK, RATE_LIMITED, PROVIDER_UNAVAILABLE, PARSE_FAILED, POLICY_UNAVAILABLE
}

data class LyricsState(
    val status: LyricsStatus = LyricsStatus.NOT_FOUND,
    val document: LyricsDocument? = null,
    val message: String = ""
)

data class LyricsQuery(val title: String, val artist: String, val album: String, val durationMs: Long, val isrc: String = "", val localMediaId: String = "")

object LyricsText {
    const val MAX_USER_OFFSET_MS = 30_000L

    // A positive per-track offset delays display. Keep negative positions so a
    // lyric stamped at zero cannot appear before its configured delay expires.
    private fun lyricPosition(positionMs: Long, userOffsetMs: Long): Long = positionMs - userOffsetMs

    fun playbackPosition(lyricTimeMs: Long, userOffsetMs: Long): Long =
        (lyricTimeMs + userOffsetMs).coerceAtLeast(0L)

    fun parse(raw: String, source: String = "Local lyrics"): LyricsDocument? = LrcParser.parse(raw, source)

    private val devanagari = Regex("[\\u0900-\\u097F]")
    private val hindiWords = Regex("[\\u0900-\\u097F]+")
    private val commonHindi = mapOf("मैं" to "main", "में" to "mein", "हैं" to "hain", "हूँ" to "hoon", "नहीं" to "nahin")
    private val hindiTransform = object : ThreadLocal<Transliterator>() {
        override fun initialValue() = Transliterator.getInstance("Devanagari-Latin")
    }
    private val latinTransform = object : ThreadLocal<Transliterator>() {
        override fun initialValue() = Transliterator.getInstance("Any-Latin; Latin-ASCII")
    }
    private val versions = setOf(
        "remix", "slowed", "reverb", "live", "acoustic", "instrumental", "karaoke", "nightcore",
        "sped", "speed", "cover", "demo", "edit", "extended", "radio", "unplugged", "orchestral",
        "solo", "male", "female", "reprise"
    )
    private val musicMarks = Regex("[\\x{1F3B5}\\x{1F3B6}\\x{266A}\\x{266B}\\x{266C}\\x{FE0F}]")

    fun cleanLine(text: String): String = text.replace(musicMarks, "").removePrefix("\uFEFF")

    fun query(title: String, artist: String, album: String, durationMs: Long, isrc: String = "", localMediaId: String = ""): LyricsQuery {
        var cleanTitle = cleanMetadata(title)
        var cleanArtist = artist.takeUnless { it.isBlank() || it.contains("unknown", true) || it == "<unknown>" }.orEmpty().trim()
        val parts = cleanTitle.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        if (parts.size == 2 && (cleanArtist.isBlank() || normalized(parts[0]).contains(normalized(cleanArtist)))) {
            if (cleanArtist.isBlank()) cleanArtist = parts[0]
            cleanTitle = parts[1]
        }
        cleanTitle = cleanMetadata(cleanTitle)
        val cleanAlbum = album.takeUnless { it.isBlank() || it.contains("unknown", true) }.orEmpty().trim()
        return LyricsQuery(cleanTitle, cleanArtist, cleanAlbum, durationMs, isrc.trim(), localMediaId)
    }

    fun cleanMetadata(text: String): String = text
        .replace(Regex("(?i)\\.(mp3|m4a|flac|wav|ogg|aac|opus)$"), "")
        .replace(Regex("(?i)\\b(?:www\\.)?[a-z0-9-]+\\.(?:com|net|in|org)\\b"), " ")
        .replace(Regex("(?i)[(\\[][^)\\]]*\\b(?:official|video|audio|lyrics?|visuali[sz]er|\\d{2,3}kbps|hd|4k|from|feat|ft)\\b[^)\\]]*[)\\]]"), " ")
        .replace(Regex("(?i)\\s+[-–—]\\s+(?:title\\s+track\\s+[-–—]\\s+)?from\\s+.+$"), " ")
        .replace(Regex("(?i)\\s+[-–—]\\s+title\\s+track$"), " ")
        .replace(Regex("(?i)\\b(?:official\\s+(?:music\\s+)?(?:video|audio)|(?:full|lyrical)\\s+(?:video|audio|song)|lyrics?\\s+video|\\d{2,3}\\s?kbps|1080p|720p|4k)\\b"), " ")
        .replace('_', ' ').replace(Regex("\\s+"), " ").trim(' ', '-', '|', ',', '.')

    private fun normalized(text: String): String = Normalizer.normalize(latinMetadata(cleanMetadata(text)), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun similarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0
        val left = a.split(' ').toSet()
        val right = b.split(' ').toSet()
        val tokens = 2.0 * left.intersect(right).size / (left.size + right.size)
        val previous = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            var diagonal = previous[0]
            previous[0] = i + 1
            for (j in b.indices) {
                val above = previous[j + 1]
                previous[j + 1] = minOf(previous[j] + 1, above + 1, diagonal + if (a[i] == b[j]) 0 else 1)
                diagonal = above
            }
        }
        val spelling = 1.0 - previous[b.length].toDouble() / maxOf(a.length, b.length)
        return maxOf(tokens, spelling)
    }

    fun titleSimilarity(wanted: String, actual: String) = similarity(normalized(wanted), normalized(actual))
    fun artistSimilarity(wanted: String, actual: String) = similarity(normalized(wanted), normalized(actual))
    fun albumSimilarity(wanted: String, actual: String) = similarity(normalized(wanted), normalized(actual))

    fun candidateScore(
        query: LyricsQuery,
        title: String,
        artist: String,
        durationSeconds: Double,
        synced: Boolean,
        album: String = ""
    ): Double? {
        val wantedTitle = normalized(query.title)
        val foundTitle = normalized(title)
        val wantedVersions = versions.intersect(wantedTitle.split(' ').toSet())
        val foundVersions = versions.intersect(foundTitle.split(' ').toSet())
        if (wantedVersions != foundVersions) return null
        val titleScore = similarity(wantedTitle, foundTitle)
        if (titleScore < (if (synced) 0.90 else 0.78)) return null
        val artistScore = similarity(normalized(query.artist), normalized(artist))
        if (query.artist.isNotBlank() && artistScore < (if (synced) 0.65 else 0.5)) return null
        val difference = abs(query.durationMs / 1000.0 - durationSeconds)
        if (query.durationMs > 0 && durationSeconds > 0) {
            if (difference > 2.0) return null
            if (query.artist.isBlank() && (titleScore < 0.95 || difference > 2.0)) return null
        } else if (query.artist.isBlank()) return null
        val durationScore = if (query.durationMs > 0 && durationSeconds > 0) (1.0 - difference / 30.0).coerceAtLeast(0.0) else 0.0
        val albumScore = if (query.album.isNotBlank() && album.isNotBlank()) similarity(normalized(query.album), normalized(album)) else 0.0
        return titleScore * 60 + artistScore * 25 + durationScore * 10 + albumScore * 5
    }

    private fun lastStartedIndex(document: LyricsDocument, timeMs: Long): Int {
        var low = 0
        var high = document.lines.lastIndex
        var result = -1
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (document.lines[middle].timeMs <= timeMs) {
                result = middle
                low = middle + 1
            } else high = middle - 1
        }
        return result
    }

    private fun explicitLineEnd(line: LyricLine): Long? {
        line.endTimeMs?.takeIf { it > line.timeMs }?.let { return it }
        var lastEnd: Long? = null
        for (word in line.words) {
            if (word.text.isBlank()) continue
            val end = word.endMs
            if (!word.hasExplicitEnd || end == null) return null
            lastEnd = maxOf(lastEnd ?: end, end)
        }
        return lastEnd?.takeIf { it > line.timeMs }
    }

    private fun lineIsActive(document: LyricsDocument, index: Int, latest: Int, timeMs: Long): Boolean {
        val line = document.lines[index]
        if (line.timeMs < 0L || timeMs < line.timeMs) return false
        val end = explicitLineEnd(line)
        // Explicit end timestamps preserve instrumental gaps. Without an end,
        // keep only the latest timestamp group, never guess a vocal duration.
        return if (end != null) timeMs < end else line.timeMs == document.lines[latest].timeMs
    }

    fun isBeforeFirstLine(document: LyricsDocument?, positionMs: Long, userOffsetMs: Long = 0L): Boolean {
        val first = document?.lines?.firstOrNull { it.timeMs >= 0L } ?: return true
        return lyricPosition(positionMs, userOffsetMs) < first.timeMs
    }

    fun activeIndex(document: LyricsDocument?, positionMs: Long, userOffsetMs: Long = 0L): Int {
        if (document == null || !document.isSynced) return -1
        val time = lyricPosition(positionMs, userOffsetMs)
        val latest = lastStartedIndex(document, time)
        if (latest < 0) return -1
        // Retain an earlier overlapping vocal only while its real end permits it.
        for (index in latest downTo 0) {
            if (lineIsActive(document, index, latest, time)) return index
        }
        return -1
    }

    fun activeIndices(document: LyricsDocument?, positionMs: Long, userOffsetMs: Long = 0L): Set<Int> {
        if (document == null || !document.isSynced) return emptySet()
        val time = lyricPosition(positionMs, userOffsetMs)
        val latest = lastStartedIndex(document, time)
        if (latest < 0) return emptySet()
        return (0..latest).filterTo(linkedSetOf()) { lineIsActive(document, it, latest, time) }
    }

    /** A word-sync upgrade must agree with the already matched line timeline. */
    fun timelinesAgree(reference: LyricsDocument, candidate: LyricsDocument): Boolean {
        if (!reference.isSynced || !candidate.isSynced) return false
        fun uniqueAnchors(document: LyricsDocument): Map<String, Long> = document.lines.asSequence()
            .filter { !it.isInstrumental && it.timeMs >= 0L }
            .map { line ->
                val key = Normalizer.normalize(latinMetadata(cleanLine(line.text)), Normalizer.Form.NFKD)
                    .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
                    .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
                key to line.timeMs
            }
            .filter { it.first.length >= 8 }
            .groupBy { it.first }
            .filterValues { it.size == 1 }
            .mapValues { it.value.single().second }
        val referenceAnchors = uniqueAnchors(reference)
        val candidateAnchors = uniqueAnchors(candidate)
        val pairs = referenceAnchors.mapNotNull { (text, at) -> candidateAnchors[text]?.let { at to it } }
        if (pairs.size < 3) return false
        val span = pairs.maxOf { it.first } - pairs.minOf { it.first }
        val minimumSpan = if (reference.identity.durationMs > 0L) {
            minOf(30_000L, reference.identity.durationMs / 3L)
        } else 30_000L
        if (span < minimumSpan) return false
        val differences = pairs.map { abs(it.first - it.second) }
        return differences.maxOrNull()!! <= 1_000L &&
            differences.count { it <= 600L } * 10 >= differences.size * 9
    }

    fun wordProgress(
        line: LyricLine,
        wordIndex: Int,
        positionMs: Long,
        userOffsetMs: Long = 0L,
        nextLineStartMs: Long? = null
    ): Float {
        val word = line.words.getOrNull(wordIndex) ?: return 0f
        val time = lyricPosition(positionMs, userOffsetMs)
        val start = maxOf(line.timeMs, word.startMs)
        if (time < start) return 0f
        val inferredEnd = line.words.getOrNull(wordIndex + 1)?.startMs
            ?: line.endTimeMs
            ?: nextLineStartMs?.takeIf { it > word.startMs }
        val suppliedEnd = word.endMs ?: inferredEnd
        val lineEnd = explicitLineEnd(line)
        val end = if (suppliedEnd != null && lineEnd != null) minOf(suppliedEnd, lineEnd)
            else suppliedEnd ?: lineEnd
        if (end == null || end <= start) return 1f
        return ((time - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f)
    }

    fun romanize(document: LyricsDocument): LyricsDocument {
        if (!document.allowRomanization) return document
        var changed = false
        val lines = document.lines.map { line ->
            val text = if (devanagari.containsMatchIn(line.text)) romanHindi(line.text).also { changed = true } else line.text
            var searchFrom = 0
            val words = line.words.map { word ->
                val wordText = if (devanagari.containsMatchIn(word.text)) romanHindi(word.text).also { changed = true } else word.text
                val start = text.indexOf(wordText, searchFrom).takeIf { it >= 0 } ?: word.startOffset
                if (start >= 0) searchFrom = start + wordText.length
                word.copy(text = wordText, startOffset = start, endOffset = if (start >= 0) start + wordText.length else word.endOffset)
            }
            line.copy(text = text, words = words)
        }
        val plain = if (devanagari.containsMatchIn(document.plainText)) romanHindi(document.plainText).also { changed = true } else document.plainText
        return document.copy(lines = lines, plainText = plain, romanized = changed || document.romanized)
    }

    fun hasHindiScript(document: LyricsDocument) = document.lines.any { devanagari.containsMatchIn(it.text) }

    fun hasLatinLyrics(document: LyricsDocument): Boolean {
        val letters = document.lines.flatMap { it.text.toList() }.filter { it.isLetter() }
        return letters.isNotEmpty() && letters.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN } >= letters.size * 0.85
    }

    private fun romanHindi(text: String): String = hindiWords.replace(text) { match ->
        val word = match.value
        commonHindi[word] ?: run {
            val scholarly = hindiTransform.get()!!.transliterate(word)
                .replace("ā", "aa").replace("ū", "oo")
                .replace("ś", "sh").replace("ṣ", "sh").replace("ṁ", "n").replace("ṃ", "n")
            var roman = latinTransform.get()!!.transliterate(scholarly)
            val last = word.last()
            if (word.length > 1 && (last in '\u0915'..'\u0939' || last in '\u0958'..'\u095F') && roman.endsWith('a')) roman = roman.dropLast(1)
            roman
        }
    }

    fun latinMetadata(text: String): String =
        latinTransform.get()!!.transliterate(if (devanagari.containsMatchIn(text)) romanHindi(text) else text)
}

