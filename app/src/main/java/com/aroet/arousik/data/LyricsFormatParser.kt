package com.aroet.arousik.data

import java.util.Locale

object LyricsFormatParser {
    fun parse(raw: String, displayName: String = "", source: String = "Local lyrics"): LyricsDocument? {
        if (raw.isBlank()) return null
        val name = displayName.lowercase(Locale.ROOT)
        val trimmed = raw.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return when {
            name.endsWith(".lyricsfile.yaml") || name.endsWith(".lyricsfile.yml") ||
                name.endsWith(".yaml") || name.endsWith(".yml") ||
                trimmed.startsWith("version:") && trimmed.contains("metadata:") ->
                LyricsfileParser.parse(raw, source)
            name.endsWith(".ttml") || name.endsWith(".xml") ||
                trimmed.startsWith("<") && trimmed.contains("<p", ignoreCase = true) ->
                TtmlParser.parse(raw, source)
            else -> LrcParser.parse(raw, source)
        }
    }
}

