package com.aroet.arousik.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class LyricsFailure(val issue: LyricsIssue, message: String, cause: Throwable? = null) : IOException(message, cause)

internal data class LrcMuxPayload(
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSeconds: Double = 0.0,
    val isrc: String = "",
    val level: String = "none",
    val instrumental: Boolean = false,
    val sourceId: String = "",
    val sourceName: String = "",
    val sourceUrl: String = "",
    val lines: List<LrcMuxLine> = emptyList()
)

internal data class LrcMuxLine(
    val text: String,
    val startMs: Long,
    val endMs: Long? = null,
    val words: List<LrcMuxWord> = emptyList()
)

internal data class LrcMuxWord(val text: String, val startMs: Long, val endMs: Long? = null)

object LrcMuxProvider {
    private const val BASE_URL = "https://api.lrcmux.dev"
    private const val MAX_RESPONSE_CHARS = 2_000_000
    private const val SOURCE_FILTER = "deezer,kugou,ytmusic"
    private val allowedSourceIds = setOf("deezer", "kugou", "ytmusic")
    private val requestMutex = Mutex()
    private var lastRequestAt = 0L
    private var retryAfterUntil = 0L

    suspend fun fetch(query: LyricsQuery): LyricsDocument? = withContext(Dispatchers.IO) {
        val address = buildRequestUrl(query) ?: return@withContext null
        val response = request(address) ?: return@withContext null
        parseResponse(query, response)
    }

    internal fun buildRequestUrl(query: LyricsQuery): String? {
        if (query.title.isBlank() || query.artist.isBlank()) return null
        val params = linkedMapOf(
            "title" to query.title,
            "artist" to query.artist,
            "level" to "word",
            "format" to "json",
            "sources" to SOURCE_FILTER
        )
        if (query.album.isNotBlank()) params["album"] = query.album
        if (query.durationMs in 1_000..3_600_000) params["duration"] = (query.durationMs / 1000L).toString()
        if (query.isrc.isNotBlank()) params["isrc"] = query.isrc
        return BASE_URL + "/get?" + params.entries.joinToString("&") {
            encode(it.key) + "=" + encode(it.value)
        }
    }

    internal fun parseResponse(query: LyricsQuery, raw: String): LyricsDocument? {
        if (raw.length > MAX_RESPONSE_CHARS) return null
        val json = JSONObject(raw)
        val track = json.optJSONObject("track") ?: return null
        val meta = json.optJSONObject("meta") ?: JSONObject()
        val trackTitle = track.optString("title").takeUnless { it == "null" }.orEmpty()
        val trackArtist = track.optString("artist").takeUnless { it == "null" }.orEmpty()
        val trackAlbum = track.optString("album").takeUnless { it == "null" }.orEmpty()
        val durationSeconds = track.optDouble("duration", 0.0).takeIf { it.isFinite() } ?: 0.0
        val source = meta.optJSONObject("source") ?: JSONObject()
        val array = json.optJSONArray("lines") ?: JSONArray()
        if (array.length() > 20_000) return null
        val parsedLines = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val wordsArray = item.optJSONArray("words") ?: JSONArray()
                val words = buildList {
                    for (wordIndex in 0 until minOf(wordsArray.length(), 500)) {
                        val word = wordsArray.optJSONObject(wordIndex) ?: continue
                        val wordText = word.optString("text").takeUnless { it == "null" } ?: continue
                        add(LrcMuxWord(
                            wordText,
                            word.optLong("start", -1L),
                            word.optLong("end", -1L).takeIf { it >= 0L }
                        ))
                    }
                }
                add(LrcMuxLine(
                    text = item.optString("text").takeUnless { it == "null" }.orEmpty(),
                    startMs = item.optLong("start", -1L),
                    endMs = item.optLong("end", -1L).takeIf { it >= 0L },
                    words = words
                ))
            }
        }
        return parsePayload(query, LrcMuxPayload(
            title = trackTitle,
            artist = trackArtist,
            album = trackAlbum,
            durationSeconds = durationSeconds,
            isrc = track.optString("isrc").takeUnless { it == "null" }.orEmpty(),
            level = meta.optString("level"),
            instrumental = meta.optBoolean("instrumental"),
            sourceId = source.optString("id").takeUnless { it == "null" }.orEmpty(),
            sourceName = source.optString("name").takeUnless { it == "null" }.orEmpty(),
            sourceUrl = source.optString("url").takeUnless { it == "null" }.orEmpty(),
            lines = parsedLines
        ))
    }

    internal fun parsePayload(query: LyricsQuery, payload: LrcMuxPayload): LyricsDocument? {
        // The upstream API aggregates multiple lyric sources; accept only the configured sources.
        if (payload.sourceId.lowercase(Locale.ROOT) !in allowedSourceIds) return null
        val title = payload.title
        val artist = payload.artist
        val album = payload.album
        val durationSeconds = payload.durationSeconds.takeIf { it.isFinite() } ?: 0.0
        val confidence = LyricsText.candidateScore(query, title, artist, durationSeconds, synced = true, album = album)
            ?: LyricsText.candidateScore(query, title, artist, durationSeconds, synced = false, album = album)
            ?: return null

        if (payload.instrumental) {
            return LyricsDocument(
                lines = emptyList(), isSynced = false, isInstrumental = true, source = "LRC-Mux",
                sourceId = payload.isrc,
                sourceProvider = payload.sourceId,
                format = "lrcmux-json",
                matchConfidence = confidence,
                cacheAllowed = false,
                identity = LyricsIdentity(title, artist, album, (durationSeconds * 1000).toLong(),
                    payload.isrc)
            )
        }

        val lines = mutableListOf<LyricLine>()
        for ((index, item) in payload.lines.withIndex()) {
            val text = item.text
            val start = item.startMs
            val end = item.endMs
            val words = mutableListOf<LyricWord>()
            var textSearchFrom = 0
            var previousWordStart = -1L
            var wordTimingValid = item.words.isNotEmpty() && item.words.size <= 500
            for (word in item.words.take(500)) {
                val wordText = word.text
                val wordStart = word.startMs
                val wordEnd = word.endMs
                if (wordText.isEmpty() || wordStart < 0L || wordStart < previousWordStart ||
                    wordEnd != null && wordEnd < wordStart) {
                    wordTimingValid = false
                    continue
                }
                val position = text.indexOf(wordText, textSearchFrom).takeIf { it >= 0 }
                    ?: text.indexOf(wordText).takeIf { it >= 0 } ?: -1
                if (position < 0) {
                    wordTimingValid = false
                    continue
                }
                words.add(LyricWord(
                    text = wordText,
                    startMs = wordStart,
                    endMs = wordEnd,
                    hasExplicitEnd = wordEnd != null,
                    startOffset = position,
                    endOffset = if (position >= 0) position + wordText.length else -1
                ))
                textSearchFrom = position + wordText.length
                previousWordStart = wordStart
            }
            val joined = words.joinToString("") { it.text }
            val lineText = if (text.isBlank() && words.isNotEmpty()) joined else LyricsText.cleanLine(text)
            val lineStart = if (start >= 0L) start else words.minOfOrNull { it.startMs } ?: -1L
            if (lineText.isBlank() || lineStart < 0L) {
                // A text-only line stays readable without fabricated synchronization.
                if (lineText.isNotBlank()) lines.add(LyricLine(-1L, lineText, stableId = "lrcmux-" + index))
            } else {
                val covered = BooleanArray(lineText.length)
                words.forEach { word ->
                    if (word.startOffset >= 0 && word.endOffset <= lineText.length) {
                        for (charIndex in word.startOffset until word.endOffset) covered[charIndex] = true
                    }
                }
                val coversAllSpokenText = lineText.indices.all { charIndex ->
                    lineText[charIndex].isWhitespace() || covered[charIndex]
                }
                val usableWords = words.takeIf { wordTimingValid && it.isNotEmpty() && coversAllSpokenText }.orEmpty()
                lines.add(LyricLine(
                    timeMs = lineStart,
                    text = lineText,
                    endTimeMs = end?.takeIf { it >= lineStart },
                    words = usableWords,
                    stableId = "lrcmux-" + index + "-" + lineStart
                ))
            }
        }
        if (lines.isEmpty()) return null
        val hasLineTiming = lines.any { it.timeMs >= 0L }
        return LyricsDocument(
            lines = lines.withIndex().sortedWith(compareBy<IndexedValue<LyricLine>> { it.value.timeMs }
                .thenBy { it.index }).map { it.value },
            isSynced = hasLineTiming,
            source = if (payload.sourceName.isBlank()) "LRC-Mux" else "LRC-Mux · " + payload.sourceName,
            sourceUrl = safeHttpsUrl(payload.sourceUrl),
            sourceId = payload.isrc,
            sourceProvider = payload.sourceId,
            format = "lrcmux-json",
            matchConfidence = confidence,
            cacheAllowed = false,
            identity = LyricsIdentity(title, artist, album, (durationSeconds * 1000).toLong(),
                payload.isrc),
            diagnostics = if (payload.level == "word" && lines.none { it.words.isNotEmpty() })
                listOf("The source reported word sync but contained no valid word timing; using line timing.") else emptyList()
        )
    }

    private suspend fun request(address: String): String? = requestMutex.withLock {
        val now = System.currentTimeMillis()
        if (now < retryAfterUntil) throw LyricsFailure(LyricsIssue.RATE_LIMITED, "LRC-Mux is temporarily rate limited")
        delay((250L - (now - lastRequestAt)).coerceAtLeast(0L))
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 8000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Arousik/8.0 (https://play.google.com/store/apps/details?id=com.aroet.arousik)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            when (val code = connection.responseCode) {
                200 -> readResponse(connection.inputStream)
                404, 400 -> null
                429 -> {
                    retryAfterUntil = parseRetryAfterUntil(connection.getHeaderField("Retry-After"))
                    throw LyricsFailure(LyricsIssue.RATE_LIMITED, "LRC-Mux is temporarily rate limited")
                }
                in 500..599 -> throw LyricsFailure(LyricsIssue.PROVIDER_UNAVAILABLE, "LRC-Mux is temporarily unavailable")
                else -> null
            }
        } catch (e: LyricsFailure) {
            throw e
        } catch (e: IOException) {
            throw LyricsFailure(LyricsIssue.NO_NETWORK, "Could not connect to LRC-Mux", e)
        } finally {
            lastRequestAt = System.currentTimeMillis()
            connection.disconnect()
        }
    }

    private fun safeHttpsUrl(value: String): String {
        return try {
            val uri = java.net.URI(value)
            if (uri.scheme == "https" && uri.host != null && uri.userInfo == null) uri.toString() else ""
        } catch (_: Exception) { "" }
    }

    private fun readResponse(stream: java.io.InputStream): String = stream.bufferedReader(Charsets.UTF_8).use { reader ->
        val output = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            if (output.length + count > MAX_RESPONSE_CHARS) {
                throw LyricsFailure(LyricsIssue.PARSE_FAILED, "LRC-Mux response exceeded the size limit")
            }
            output.append(buffer, 0, count)
        }
        output.toString()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

