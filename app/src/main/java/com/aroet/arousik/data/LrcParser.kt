package com.aroet.arousik.data

import java.util.Locale

object LrcParser {
    private const val MAX_CHARS = 1_000_000
    private const val MAX_LINES = 20_000
    private val lineTimestamp = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
    private val wordTimestamp = Regex("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>")
    private val metadataTag = Regex("^\\s*\\[([a-zA-Z]+):(.*)]\\s*$")
    private val offsetTag = Regex("(?im)^\\s*\\[offset:([+-]?\\d+)]\\s*$")
    private val instrumentalText = Regex("(instrumental( intro| break| outro)?|music outro|interlude)", RegexOption.IGNORE_CASE)

    fun parse(raw: String, source: String = "Local lyrics"): LyricsDocument? {
        if (raw.length > MAX_CHARS) return null
        val input = raw.removePrefix("\uFEFF")
        val offsetMs = offsetTag.find(input)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        var title = ""
        var artist = ""
        var album = ""
        val timed = mutableListOf<Pair<Int, LyricLine>>()
        val plain = mutableListOf<String>()

        input.lineSequence().take(MAX_LINES + 1).forEachIndexed { lineNumber, rawLine ->
            if (lineNumber >= MAX_LINES) return@forEachIndexed
            val meta = metadataTag.matchEntire(rawLine)
            if (meta != null) {
                when (meta.groupValues[1].lowercase(Locale.ROOT)) {
                    "ti" -> title = meta.groupValues[2]
                    "ar" -> artist = meta.groupValues[2]
                    "al" -> album = meta.groupValues[2]
                }
                return@forEachIndexed
            }
            val lineMarks = lineTimestamp.findAll(rawLine).toList()
            if (lineMarks.isEmpty()) {
                if (rawLine.isNotBlank() && !rawLine.trimStart().startsWith("[offset:", true)) plain.add(LyricsText.cleanLine(rawLine))
                return@forEachIndexed
            }

            val body = lineTimestamp.replace(rawLine, "")
            val wordMarks = wordTimestamp.findAll(body).filter { parseTime(it.groupValues) != null }.toList()
            val lineWords = mutableListOf<LyricWord>()
            val fullText = StringBuilder()
            if (wordMarks.isEmpty()) {
                fullText.append(body)
            } else {
                var cursor = 0
                wordMarks.forEachIndexed { wordIndex, mark ->
                    fullText.append(body.substring(cursor, mark.range.first))
                    val wordText = LyricsText.cleanLine(body.substring(mark.range.last + 1, wordMarks.getOrNull(wordIndex + 1)?.range?.first ?: body.length))
                    val wordStart = (parseTime(mark.groupValues)!! - offsetMs).coerceAtLeast(0L)
                    val wordEnd = wordMarks.getOrNull(wordIndex + 1)?.let { next ->
                        (parseTime(next.groupValues)!! - offsetMs).coerceAtLeast(0L)
                    }
                    val startOffset = fullText.length
                    fullText.append(wordText)
                    lineWords.add(LyricWord(wordText, wordStart, wordEnd, hasExplicitEnd = false,
                        startOffset = startOffset, endOffset = fullText.length))
                    cursor = wordMarks.getOrNull(wordIndex + 1)?.range?.first ?: body.length
                }
            }
            val text = if (wordMarks.isEmpty()) LyricsText.cleanLine(fullText.toString()).trim()
                else LyricsText.cleanLine(fullText.toString())
            val isInstrumental = text.isBlank() || instrumentalText.matches(text.trim('[', ']', ' '))
            val firstBase = parseTime(lineMarks.first().groupValues) ?: 0L
            for (mark in lineMarks) {
                val baseTime = parseTime(mark.groupValues) ?: continue
                val safeStart = (baseTime - offsetMs).coerceAtLeast(0L)
                val delta = safeStart - (firstBase - offsetMs).coerceAtLeast(0L)
                val words = lineWords.map { word -> word.copy(
                    startMs = (word.startMs + delta).coerceAtLeast(0L),
                    endMs = word.endMs?.let { (it + delta).coerceAtLeast(0L) }
                ) }
                timed.add(lineNumber to LyricLine(
                    timeMs = safeStart,
                    text = if (text.isBlank()) "Instrumental" else text,
                    isInstrumental = isInstrumental,
                    words = words,
                    stableId = "lrc-" + lineNumber + "-" + safeStart
                ))
            }
        }

        val lines = timed.sortedWith(compareBy<Pair<Int, LyricLine>> { it.second.timeMs }.thenBy { it.first })
            .map { it.second }
        if (lines.isNotEmpty() && lines.any { !it.isInstrumental }) {
            return LyricsDocument(
                lines = lines,
                isSynced = true,
                source = source,
                format = if (lines.any { it.words.isNotEmpty() }) "enhanced-lrc" else "lrc",
                plainText = plain.takeIf { it.isNotEmpty() }?.joinToString("\n").orEmpty(),
                identity = LyricsIdentity(title = title, artist = artist, album = album)
            )
        }
        if (lines.isNotEmpty() && lines.all { it.isInstrumental }) {
            return LyricsDocument(lines, isSynced = true, isInstrumental = true, source = source,
                format = "lrc",
                identity = LyricsIdentity(title = title, artist = artist, album = album))
        }
        val plainLines = if (plain.isNotEmpty()) plain else input.lineSequence()
            .map(LyricsText::cleanLine)
            .filter { it.isNotBlank() && !metadataTag.matches(it) && !lineTimestamp.containsMatchIn(it) }
            .take(MAX_LINES).toList()
        return plainLines.takeIf { it.isNotEmpty() }?.let {
            LyricsDocument(
                lines = it.mapIndexed { index, value -> LyricLine(-1L, value, stableId = "plain-" + index) },
                isSynced = false,
                source = source,
                format = "plain-text",
                plainText = it.joinToString("\n"),
                identity = LyricsIdentity(title = title, artist = artist, album = album)
            )
        }
    }

    private fun parseTime(groups: List<String>): Long? {
        val minutes = groups.getOrNull(1)?.toLongOrNull() ?: return null
        val seconds = groups.getOrNull(2)?.toLongOrNull() ?: return null
        if (seconds >= 60) return null
        val fraction = groups.getOrNull(3).orEmpty().padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return (minutes * 60 + seconds) * 1000 + fraction
    }
}

fun parseLrc(raw: String, source: String = "Local lyrics"): LyricsDocument? = LrcParser.parse(raw, source)

