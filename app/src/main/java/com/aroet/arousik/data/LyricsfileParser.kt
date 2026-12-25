package com.aroet.arousik.data

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

object LyricsfileParser {
    private const val MAX_CHARS = 1_000_000
    private const val MAX_LINES = 10_000
    private const val MAX_WORDS = 100_000

    fun parse(raw: String, source: String = "Lyricsfile"): LyricsDocument? {
        if (raw.isBlank() || raw.length > MAX_CHARS) return null
        return try {
            val options = LoaderOptions().apply {
                setAllowDuplicateKeys(false)
                setMaxAliasesForCollections(0)
                setNestingDepthLimit(24)
                setCodePointLimit(MAX_CHARS)
            }
            val root = Yaml(SafeConstructor(options)).load<Any?>(raw) as? Map<*, *> ?: return null
            val version = root["version"] as? String ?: return null
            if (version != "1.0") return null
            val metadata = root["metadata"] as? Map<*, *> ?: return null
            val title = (metadata["title"] as? String)?.takeIf { it.isNotBlank() } ?: return null
            val artist = (metadata["artist"] as? String)?.takeIf { it.isNotBlank() } ?: return null
            val album = metadata["album"] as? String ?: ""
            val duration = integer(metadata["duration_ms"]) ?: 0L
            if (duration < 0L) return null
            val language = metadata["language"] as? String ?: ""
            val instrumental = metadata["instrumental"] as? Boolean ?: false
            val diagnostics = mutableListOf<String>()
            if (metadata.containsKey("offset_ms")) diagnostics.add("Lyricsfile metadata.offset_ms is ignored because its meaning is not standardized.")

            val rawLines = root["lines"] as? List<*> ?: emptyList<Any?>()
            if (rawLines.size > MAX_LINES) return null
            val lines = mutableListOf<LyricLine>()
            var wordCount = 0
            rawLines.forEachIndexed { index, rawLine ->
                val item = rawLine as? Map<*, *> ?: return@forEachIndexed
                val text = item["text"] as? String ?: return@forEachIndexed
                val start = integer(item["start_ms"]) ?: return@forEachIndexed
                val end = integer(item["end_ms"])
                if (start < 0L || (end != null && end < start)) {
                    diagnostics.add("Invalid line timing at index " + index + ".")
                    return@forEachIndexed
                }
                val rawWords = item["words"] as? List<*> ?: emptyList<Any?>()
                wordCount += rawWords.size
                if (wordCount > MAX_WORDS) return null
                val parsedWords = mutableListOf<LyricWord>()
                var previousStart = -1L
                val concat = StringBuilder()
                var validWords = rawWords.isNotEmpty()
                rawWords.forEach { rawWord ->
                    val word = rawWord as? Map<*, *>
                    val wordText = word?.get("text") as? String
                    val wordStart = integer(word?.get("start_ms"))
                    val wordEnd = integer(word?.get("end_ms"))
                    if (wordText == null || wordStart == null || wordStart < 0L ||
                        (wordEnd != null && wordEnd < wordStart) || wordStart < previousStart) {
                        validWords = false
                        return@forEach
                    }
                    val offset = concat.length
                    concat.append(wordText)
                    parsedWords.add(LyricWord(wordText, wordStart, wordEnd,
                        hasExplicitEnd = wordEnd != null, startOffset = offset, endOffset = concat.length))
                    previousStart = wordStart
                }
                if (validWords && concat.toString() != text) {
                    validWords = false
                    diagnostics.add("Word text does not reconstruct line " + index + "; using line timing.")
                }
                val words = if (validWords) parsedWords else emptyList()
                if (rawWords.isNotEmpty() && !validWords && diagnostics.none { it.contains("line " + index) }) {
                    diagnostics.add("Invalid word timing at line " + index + "; using line timing.")
                }
                lines.add(LyricLine(
                    timeMs = start,
                    text = text,
                    isInstrumental = false,
                    endTimeMs = end,
                    words = words,
                    stableId = "lyricsfile-" + index + "-" + start
                ))
            }
            if (instrumental && (lines.isNotEmpty() || (root["plain"] as? String).orEmpty().isNotBlank())) return null
            val plain = root["plain"] as? String ?: ""
            if (!instrumental && lines.isEmpty() && plain.isBlank()) return null
            val normalizedLines = lines.withIndex()
                .sortedWith(compareBy<IndexedValue<LyricLine>> { it.value.timeMs }.thenBy { it.index })
                .map { it.value }
            val synced = normalizedLines.isNotEmpty()
            val plainLines = plain.split('\n').toMutableList().apply {
                // YAML block scalars commonly end with one newline; it is not an empty lyric row.
                while (lastOrNull()?.isEmpty() == true) removeAt(lastIndex)
            }
            val displayLines = if (synced) normalizedLines else plainLines
                .mapIndexed { index, line -> LyricLine(-1L, line, stableId = "lyricsfile-plain-" + index) }
            LyricsDocument(
                lines = if (instrumental) emptyList() else displayLines,
                isSynced = synced,
                isInstrumental = instrumental,
                source = source,
                format = "lyricsfile",
                formatVersion = version,
                plainText = plain,
                identity = LyricsIdentity(title, artist, album, duration, language = language),
                diagnostics = diagnostics
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun integer(value: Any?): Long? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        is Short -> value.toLong()
        is Byte -> value.toLong()
        else -> null
    }
}

