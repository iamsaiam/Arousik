package com.aroet.arousik.data

import android.content.Context
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.aroet.arousik.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

object LyricsHelper {
    private const val MAX_LYRICS_BYTES = 1_000_000
    private const val CACHE_LIMIT_BYTES = 32L * 1024 * 1024
    private const val MANUAL_OVERRIDE_LIMIT_BYTES = 32L * 1024 * 1024
    private val requestMutex = Mutex()
    private val loadCoordinator = LyricsLoadCoordinator()
    private var lastRequestAt = 0L
    private var retryAfterUntil = 0L

    suspend fun load(
        song: Song,
        context: Context,
        forceRefresh: Boolean = false,
        provider: LyricsProvider = LyricsProvider.AUTOMATIC
    ): LyricsDocument? {
        val query = LyricsText.query(song.title, song.artist, song.album, song.duration, localMediaId = song.id.toString())
        val flightKey = listOf(song.id, query.title, query.artist, query.album, query.durationMs, provider.key, forceRefresh).joinToString("|")
        return loadCoordinator.run(flightKey) {
            loadUnshared(song, context, forceRefresh, provider, query)
        }
    }

    private suspend fun loadUnshared(
        song: Song,
        context: Context,
        forceRefresh: Boolean,
        provider: LyricsProvider,
        query: LyricsQuery
    ): LyricsDocument? = withContext(Dispatchers.IO) {
        loadManualOverride(song, context)?.let { return@withContext LyricsText.romanize(it) }

        val local = loadLocal(song, context)
        // Untimed embedded text remains a fallback while we look for real timestamps.
        if (local?.isSynced == true || local?.isInstrumental == true) {
            return@withContext LyricsText.romanize(local)
        }

        val identityKey = listOf(query.title, query.artist, query.album, query.durationMs, query.localMediaId).joinToString("|")
        val key = sha256("v6|${provider.key}|$identityKey")
        val cacheDir = File(context.filesDir, "lyrics").apply { mkdirs() }
        pruneCache(cacheDir)
        val cacheFile = File(cacheDir, "$key.json")
        val legacyCaches = legacyCacheFiles(cacheDir, provider, query)
        // Retain recognized older sources, but discard legacy entries with unknown provenance.
        val cachedPair = (listOf(cacheFile) + legacyCaches).distinct().firstNotNullOfOrNull { file ->
            val document = readCache(file) ?: return@firstNotNullOfOrNull null
            if (!LyricsCachePolicy.mayReadRemoteCache(document)) {
                runCatching { file.delete() }
                return@firstNotNullOfOrNull null
            }
            document to file
        }
        val cached = cachedPair?.first
        val cacheAge = cachedPair?.second?.let { System.currentTimeMillis() - it.lastModified() } ?: Long.MAX_VALUE
        if (cached != null && (cached.isSynced || cached.isInstrumental) &&
            LyricsCachePolicy.isFresh(cached, cacheAge, forceRefresh)) {
            return@withContext LyricsText.romanize(cached)
        }
        val missFile = File(cacheDir, "$key.miss")
        val fallback = local ?: cached
        if (missFile.isFile && LyricsCachePolicy.isNegativeHit(
                System.currentTimeMillis() - missFile.lastModified(), forceRefresh
            )) {
            fallback?.let { return@withContext LyricsText.romanize(it) }
            return@withContext null
        }
        try {
            val online = fetch(query, provider)
            currentCoroutineContext().ensureActive()
            if (online != null) {
                runCatching { missFile.delete() }
                if (LyricsCachePolicy.mayWriteRemote(provider, online)) {
                    runCatching { writeCache(cacheFile, online) }
                    pruneCache(cacheDir)
                }
                val selected = if (online.isSynced || local == null) online else local
                return@withContext LyricsText.romanize(selected)
            }
            runCatching { missFile.writeText(System.currentTimeMillis().toString()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (fallback == null) throw e
        }
        fallback?.let { LyricsText.romanize(it) }
    }

    private fun legacyCacheFiles(cacheDir: File, provider: LyricsProvider, query: LyricsQuery): List<File> {
        val identity = listOf(query.title, query.artist, query.album, query.durationMs).joinToString("|")
        val previousKeys = listOf(
            "v5|${provider.key}|disabled|$identity",
            "v4|${provider.key}|disabled|$identity",
            "v4|${provider.key}|$identity"
        )
        return previousKeys.map { File(cacheDir, sha256(it) + ".json") }
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private suspend fun fetch(query: LyricsQuery, provider: LyricsProvider): LyricsDocument? {
        var failure: IOException? = null
        suspend fun attempt(source: LyricsProvider): LyricsDocument? = try {
            if (LyricsProviderPolicies.isBlockedByPolicy(source)) {
                throw LyricsFailure(LyricsIssue.POLICY_UNAVAILABLE, source.label + " is disabled by its lyrics usage policy")
            }
            when (source) {
                LyricsProvider.LRCLIB -> fetchLrclib(query)
                LyricsProvider.LRCMUX -> LrcMuxProvider.fetch(query)
                LyricsProvider.LYRICS_OVH -> fetchOvh(query)
                LyricsProvider.AUTOMATIC -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            failure = e
            null
        } catch (e: org.json.JSONException) {
            failure = LyricsFailure(LyricsIssue.PARSE_FAILED, "Lyrics provider returned malformed data", e)
            null
        }

        if (provider != LyricsProvider.AUTOMATIC) {
            val result = attempt(provider)
            if (result == null) failure?.let { throw it }
            return result
        }

        val primary = attempt(LyricsProvider.LRCLIB)
        if (primary?.isWordSynced == true) return primary

        val mux = attempt(LyricsProvider.LRCMUX)
        if (mux?.isSynced == true && (mux.isWordSynced || primary?.isSynced != true) &&
            (primary == null || mux.matchConfidence >= primary.matchConfidence - 2.0) &&
            (primary?.isSynced != true || LyricsText.timelinesAgree(primary, mux))) {
            return mux
        }
        if (primary != null) return primary
        if (mux != null) return mux

        val ovh = attempt(LyricsProvider.LYRICS_OVH)
        if (ovh != null) return ovh
        failure?.let { throw it }
        return null
    }

    private suspend fun fetchLrclib(query: LyricsQuery): LyricsDocument? {
        if (query.title.isBlank() || query.artist.isBlank()) return null
        val base = "https://lrclib.net/api"
        val endpoints = mutableListOf<String>()
        val exact = mutableMapOf("track_name" to query.title, "artist_name" to query.artist)
        if (query.album.isNotBlank()) exact["album_name"] = query.album
        if (query.durationMs in 1000..3_600_000) exact["duration"] = (query.durationMs / 1000.0).toString()
        endpoints.add("$base/get?" + params(exact))
        val leadArtist = query.artist.split(Regex("(?i)\\s*(?:&|,|/|\\bfeat\\.?|\\bft\\.?)\\s*")).first().trim()
        endpoints.add("$base/search?" + params(mapOf("track_name" to query.title, "artist_name" to leadArtist)))
        val latinTitle = LyricsText.latinMetadata(query.title)
        if (!latinTitle.equals(query.title, ignoreCase = true)) {
            val latinQuery = mutableMapOf("track_name" to latinTitle)
            if (query.artist.isNotBlank()) latinQuery["artist_name"] = LyricsText.latinMetadata(query.artist)
            endpoints.add("$base/search?" + params(latinQuery))
        }

        var best: Pair<Double, LyricsDocument>? = null
        var failure: IOException? = null
        for (endpoint in endpoints.distinct()) {
            currentCoroutineContext().ensureActive()
            try {
                val response = request(endpoint) ?: continue
                val records = if (response.trimStart().startsWith("[")) JSONArray(response)
                    else JSONArray().put(JSONObject(response))
                for (index in 0 until records.length()) {
                    val match = candidate(query, records.getJSONObject(index)) ?: continue
                    val syncBonus = when (match.second.mode) {
                        LyricsMode.WORD_SYNC -> 30.0
                        LyricsMode.LINE_SYNC -> 15.0
                        else -> 0.0
                    }
                    val romanBonus = if (best?.second?.let { LyricsText.hasHindiScript(it) } == true &&
                        LyricsText.hasLatinLyrics(match.second)) 0.01 else 0.0
                    val rank = match.first * 1000.0 + syncBonus + romanBonus
                    if (best == null || rank > best.first) best = rank to match.second
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                failure = e
            } catch (_: org.json.JSONException) {
                failure = LyricsFailure(LyricsIssue.PARSE_FAILED, "LRCLIB returned invalid JSON")
            }
        }
        best?.second?.let { return it }
        failure?.let { throw it }
        return null
    }

    private fun candidate(query: LyricsQuery, json: JSONObject): Pair<Double, LyricsDocument>? {
        val title = json.optString("trackName", json.optString("name")).takeUnless { it == "null" }.orEmpty()
        val artist = json.optString("artistName").takeUnless { it == "null" }.orEmpty()
        val album = json.optString("albumName").takeUnless { it == "null" }.orEmpty()
        val duration = json.optDouble("duration", 0.0).takeIf { it.isFinite() } ?: 0.0
        val metadataScore = LyricsText.candidateScore(query, title, artist, duration, synced = true, album = album)
            ?: LyricsText.candidateScore(query, title, artist, duration, synced = false, album = album)
            ?: return null
        val id = json.optLong("id", 0L).takeIf { it > 0L }?.toString().orEmpty()
        val identity = LyricsIdentity(title, artist, album, (duration * 1000).toLong())
        val advertisedWordSync = json.optBoolean("hasWordSync", false)
        val rawLyricsfile = json.optString("lyricsfile").takeUnless { it == "null" }.orEmpty()
        if (rawLyricsfile.isNotBlank()) {
            val fileDoc = LyricsfileParser.parse(rawLyricsfile, "LRCLIB")
            if (fileDoc != null) {
                val fileIdentityOkay = when {
                    fileDoc.identity.title.isNotBlank() && LyricsText.titleSimilarity(query.title, fileDoc.identity.title) < 0.90 -> false
                    fileDoc.identity.artist.isNotBlank() && LyricsText.artistSimilarity(query.artist, fileDoc.identity.artist) < 0.65 -> false
                    fileDoc.identity.durationMs > 0L && query.durationMs > 0L &&
                        abs(fileDoc.identity.durationMs - query.durationMs) > 2_000L -> false
                    else -> true
                }
                if (fileIdentityOkay && (fileDoc.isWordSynced || fileDoc.isSynced || fileDoc.plainText.isNotBlank() || fileDoc.isInstrumental)) {
                    val fileIsTimed = fileDoc.isSynced || fileDoc.isWordSynced
                    val fileScore = LyricsText.candidateScore(query,
                        fileDoc.identity.title.ifBlank { title }, fileDoc.identity.artist.ifBlank { artist },
                        if (fileDoc.identity.durationMs > 0L) fileDoc.identity.durationMs / 1000.0 else duration,
                        synced = fileIsTimed,
                        album = fileDoc.identity.album.ifBlank { album }
                    )
                    if (fileScore != null) return fileScore to fileDoc.copy(
                        source = "LRCLIB",
                        sourceId = id,
                        sourceProvider = "lrclib",
                        identity = identity,
                        matchConfidence = fileScore,
                        cacheAllowed = false,
                        diagnostics = fileDoc.diagnostics + if (advertisedWordSync && !fileDoc.isWordSynced) {
                            listOf("LRCLIB advertised word sync, but the returned words did not validate; using the verified timing level.")
                        } else emptyList()
                    )
                }
            }
        }

        if (json.optBoolean("instrumental")) {
            return metadataScore to LyricsDocument(
                emptyList(), isSynced = false, isInstrumental = true, source = "LRCLIB",
                sourceId = id, sourceProvider = "lrclib", matchConfidence = metadataScore,
                identity = identity, cacheAllowed = false
            )
        }
        val synced = json.optString("syncedLyrics").takeUnless { it == "null" }.orEmpty()
        val parsed = LyricsText.parse(synced, "LRCLIB")
        if (parsed?.isSynced == true) {
            val score = LyricsText.candidateScore(query, title, artist, duration, synced = true, album = album)
            if (score != null) return score to parsed.copy(
                sourceId = id, sourceProvider = "lrclib", matchConfidence = score, identity = identity,
                cacheAllowed = false,
                diagnostics = if (advertisedWordSync) listOf(
                    "LRCLIB advertised word sync, but no valid word timings were present; using line timing."
                ) else emptyList()
            )
        }
        val plain = json.optString("plainLyrics").takeUnless { it == "null" }.orEmpty()
        val document = LyricsText.parse(plain, "LRCLIB") ?: return null
        val score = LyricsText.candidateScore(query, title, artist, duration, synced = false, album = album) ?: return null
        return score to document.copy(
            sourceId = id, sourceProvider = "lrclib", matchConfidence = score, identity = identity,
            cacheAllowed = false,
            diagnostics = if (advertisedWordSync) listOf(
                "LRCLIB advertised word sync, but no valid synchronized lines were present; using plain lyrics."
            ) else emptyList()
        )
    }

    private suspend fun fetchOvh(query: LyricsQuery): LyricsDocument? {
        if (query.title.isBlank() || query.artist.isBlank()) return null
        val response = request("https://api.lyrics.ovh/v1/" + encode(query.artist) + "/" + encode(query.title)) ?: return null
        val text = JSONObject(response).optString("lyrics").takeUnless { it == "null" }.orEmpty()
        val plain = text.lines().filterNot { it.startsWith("Paroles de la chanson ") }.joinToString("\n")
        val parsed = LyricsText.parse(plain, "lyrics.ovh") ?: return null
        return parsed.copy(
            source = "lyrics.ovh · artist/title lookup",
            sourceProvider = "lyrics.ovh",
            format = "plain-text",
            identity = LyricsIdentity(query.title, query.artist, query.album, query.durationMs),
            matchConfidence = 0.0,
            cacheAllowed = false,
            diagnostics = listOf("lyrics.ovh provides no returned track metadata; this fallback is matched only by the exact artist/title request.")
        )
    }

    suspend fun importManualOverride(song: Song, uri: Uri, context: Context): LyricsDocument? = withContext(Dispatchers.IO) {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }
        }.getOrDefault("").orEmpty()
        val raw = context.contentResolver.openInputStream(uri)?.use { readLimited(it) }
            ?: throw IOException("Could not open the selected lyrics file")
        val parsed = LyricsFormatParser.parse(raw, name, "Manual lyrics")
            ?: throw LyricsFailure(LyricsIssue.PARSE_FAILED, "The selected file is not a supported lyrics document")
        val identity = parsed.identity.takeIf { it.title.isNotBlank() || it.artist.isNotBlank() }
            ?: LyricsIdentity(song.title, song.artist, song.album, song.duration)
        val document = parsed.copy(identity = identity, source = "Manual lyrics", sourceProvider = "local", cacheAllowed = true)
        val directory = File(context.filesDir, "lyrics/manual").apply { mkdirs() }
        val target = File(directory, song.id.toString() + ".json")
        val rawCopy = JSONObject().put("name", name).put("raw", raw).put("savedAt", System.currentTimeMillis())
        val temp = File(directory, song.id.toString() + ".tmp")
        temp.writeText(rawCopy.toString(), Charsets.UTF_8)
        val currentBytes = directory.listFiles { file -> file.extension == "json" }
            ?.filterNot { it == target }?.sumOf { it.length() } ?: 0L
        if (currentBytes + temp.length() > MANUAL_OVERRIDE_LIMIT_BYTES) {
            temp.delete()
            throw IOException("Manual lyrics storage is full; remove an existing correction before importing more.")
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException("Could not save the manual lyrics override")
        }
        document
    }

    fun removeManualOverride(song: Song, context: Context) {
        File(context.filesDir, "lyrics/manual/" + song.id + ".json").delete()
    }

    private fun loadManualOverride(song: Song, context: Context): LyricsDocument? {
        val file = File(context.filesDir, "lyrics/manual/" + song.id + ".json")
        if (!file.isFile || file.length() > MAX_LYRICS_BYTES * 6L) return null
        return try {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val parsed = LyricsFormatParser.parse(json.getString("raw"), json.optString("name"), "Manual lyrics")
            parsed?.copy(
                source = "Manual lyrics",
                sourceProvider = "local",
                identity = parsed.identity.takeIf { it.title.isNotBlank() || it.artist.isNotBlank() }
                    ?: LyricsIdentity(song.title, song.artist, song.album, song.duration)
            )
        } catch (_: Exception) { null }
    }

    private fun loadLocal(song: Song, context: Context): LyricsDocument? {
        val candidates = mutableListOf<LyricsDocument>()
        if (song.data.isNotBlank()) {
            val file = File(song.data)
            val parent = file.parentFile
            if (parent != null) {
                val base = file.nameWithoutExtension
                val sidecars = listOf(
                    "$base.lrc", "$base.ttml", "$base.lyricsfile.yaml", "$base.yaml", "$base.yml", "$base.txt"
                )
                for (name in sidecars) {
                    val sidecar = File(parent, name)
                    try {
                        if (sidecar.isFile && sidecar.length() in 1..MAX_LYRICS_BYTES.toLong()) {
                            val parsed = LyricsFormatParser.parse(sidecar.readText(Charsets.UTF_8), name, "Local lyrics")
                                ?: continue
                            val identity = parsed.identity
                            if (identity.title.isNotBlank() && LyricsText.titleSimilarity(song.title, identity.title) < 0.90) continue
                            if (identity.artist.isNotBlank() && LyricsText.artistSimilarity(song.artist, identity.artist) < 0.65) continue
                            if (identity.album.isNotBlank() && song.album.isNotBlank() &&
                                LyricsText.albumSimilarity(song.album, identity.album) < 0.65) continue
                            if (identity.durationMs > 0L && song.duration > 0L &&
                                abs(identity.durationMs - song.duration) > 2_000L) continue
                            candidates.add(parsed.copy(sourceProvider = "local"))
                        }
                    } catch (_: IOException) { } catch (_: SecurityException) { }
                }
            }
        }
        val sidecar = candidates.maxByOrNull { document ->
            when (document.mode) {
                LyricsMode.WORD_SYNC -> 3
                LyricsMode.LINE_SYNC -> 2
                LyricsMode.PLAIN -> 1
                else -> 0
            }
        }
        if (sidecar?.isSynced == true || sidecar?.isInstrumental == true) return sidecar

        val tag = readEmbeddedId3Tag(song, context) ?: return sidecar
        val synchronized = Id3LyricsParser.parseSynchronized(tag)
        if (synchronized != null) return synchronized.copy(
            source = "Embedded ID3 lyrics",
            sourceProvider = "local",
            identity = LyricsIdentity(song.title, song.artist, song.album, song.duration),
            cacheAllowed = true,
            diagnostics = synchronized.diagnostics + "Read timestamped lyrics from this audio file's ID3 tag."
        )
        if (sidecar != null) return sidecar
        val embedded = Id3LyricsParser.parse(tag) ?: return null
        val parsed = LyricsText.parse(embedded, "Embedded ID3 lyrics") ?: return null
        return parsed.copy(
            source = "Embedded ID3 lyrics",
            sourceProvider = "local",
            format = "ID3v2 USLT",
            identity = LyricsIdentity(song.title, song.artist, song.album, song.duration),
            cacheAllowed = true,
            diagnostics = parsed.diagnostics + "Read unsynchronized lyrics from this audio file's ID3 tag."
        )
    }

    private fun readEmbeddedId3Tag(song: Song, context: Context): ByteArray? {
        val path = song.data.takeIf { it.isNotBlank() }?.let(::File)
        val stream = try {
            when {
                path?.isFile == true -> FileInputStream(path)
                song.data.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(song.data))
                song.id > 10L -> context.contentResolver.openInputStream(
                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
                )
                else -> null
            }
        } catch (_: IOException) { null } catch (_: SecurityException) { null } ?: return null

        return try {
            stream.use { input -> Id3LyricsParser.readTag(input) }
        } catch (_: IOException) { null } catch (_: SecurityException) { null }
    }

    private fun readCache(file: File): LyricsDocument? = try {
        if (!file.isFile || file.length() > 2_000_000L) null else {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            when (json.optInt("version")) {
                3 -> {
                    val array = json.getJSONArray("lines")
                    val lines = (0 until array.length()).map { index ->
                        val line = array.getJSONObject(index)
                        LyricLine(line.getLong("time"), LyricsText.cleanLine(line.getString("text")), line.optBoolean("instrumental"))
                    }.sortedBy { it.timeMs }
                    LyricsDocument(lines, json.getBoolean("synced"), json.optBoolean("instrumental"),
                        source = json.optString("source", "LRCLIB"))
                }
                4 -> {
                    val array = json.getJSONArray("lines")
                    val lines = (0 until array.length()).map { index ->
                        val item = array.getJSONObject(index)
                        val wordArray = item.optJSONArray("words") ?: JSONArray()
                        val words = (0 until wordArray.length()).map { wordIndex ->
                            val word = wordArray.getJSONObject(wordIndex)
                            LyricWord(word.getString("text"), word.getLong("start"),
                                word.optLong("end", -1L).takeIf { it >= 0L }, word.optBoolean("explicitEnd"),
                                word.optInt("startOffset", -1), word.optInt("endOffset", -1))
                        }
                        LyricLine(item.getLong("time"), item.getString("text"), item.optBoolean("instrumental"),
                            item.optLong("end", -1L).takeIf { it >= 0L }, words, item.optString("id"))
                    }
                    val identity = json.optJSONObject("identity")?.let {
                        LyricsIdentity(it.optString("title"), it.optString("artist"), it.optString("album"),
                            it.optLong("duration"), it.optString("isrc"), it.optString("language"))
                    } ?: LyricsIdentity()
                    LyricsDocument(
                        lines, json.optBoolean("synced"), json.optBoolean("instrumental"),
                        source = json.optString("source", "LRCLIB"), sourceId = json.optString("sourceId"),
                        sourceProvider = json.optString("sourceProvider"), format = json.optString("format"),
                        formatVersion = json.optString("formatVersion"), matchConfidence = json.optDouble("confidence"),
                        plainText = json.optString("plain"), identity = identity,
                        cacheAllowed = json.optBoolean("cacheAllowed", true), timingOffsetMs = json.optLong("timingOffset")
                    )
                }
                else -> null
            }
        }
    } catch (_: Exception) { null }

    private fun writeCache(file: File, document: LyricsDocument) {
        file.parentFile?.mkdirs()
        val lines = JSONArray()
        document.lines.forEach { line ->
            val words = JSONArray()
            line.words.forEach { word ->
                words.put(JSONObject().put("text", word.text).put("start", word.startMs)
                    .put("end", word.endMs ?: -1L).put("explicitEnd", word.hasExplicitEnd)
                    .put("startOffset", word.startOffset).put("endOffset", word.endOffset))
            }
            lines.put(JSONObject().put("time", line.timeMs).put("text", line.text)
                .put("instrumental", line.isInstrumental).put("end", line.endTimeMs ?: -1L)
                .put("id", line.stableId).put("words", words))
        }
        val identity = JSONObject().put("title", document.identity.title).put("artist", document.identity.artist)
            .put("album", document.identity.album).put("duration", document.identity.durationMs)
            .put("isrc", document.identity.isrc).put("language", document.identity.language)
        val json = JSONObject().put("version", 4).put("synced", document.isSynced)
            .put("instrumental", document.isInstrumental).put("source", document.source)
            .put("sourceId", document.sourceId).put("sourceProvider", document.sourceProvider)
            .put("format", document.format).put("formatVersion", document.formatVersion)
            .put("confidence", document.matchConfidence).put("plain", document.plainText)
            .put("identity", identity).put("cacheAllowed", document.cacheAllowed)
            .put("timingOffset", document.timingOffsetMs).put("lines", lines)
        val pending = File(file.parentFile, file.name + ".tmp")
        pending.writeText(json.toString(), Charsets.UTF_8)
        if (!pending.renameTo(file)) pending.delete()
    }

    private fun pruneCache(cacheDir: File) {
        val now = System.currentTimeMillis()
        cacheDir.listFiles { file -> file.extension == "miss" }?.forEach { file ->
            if (now - file.lastModified() > 120_000L) file.delete()
        }
        val files = cacheDir.listFiles { file -> file.extension == "json" }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        files.forEach { file ->
            val expired = now - file.lastModified() > 7 * 86_400_000L
            if (expired || total > CACHE_LIMIT_BYTES) {
                total -= file.length()
                file.delete()
            }
        }
    }

    private suspend fun request(address: String): String? = requestMutex.withLock {
        val now = System.currentTimeMillis()
        if (address.contains("lrclib.net") && now < retryAfterUntil) {
            throw LyricsFailure(LyricsIssue.RATE_LIMITED, "LRCLIB is temporarily rate limited")
        }
        delay((300L - (now - lastRequestAt)).coerceAtLeast(0L))
        currentCoroutineContext().ensureActive()
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 7000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Arousik/10.0 (https://play.google.com/store/apps/details?id=com.aroet.arousik)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            when (val code = connection.responseCode) {
                200 -> {
                    val contentType = connection.contentType.orEmpty().lowercase(Locale.ROOT)
                    if (contentType.isNotBlank() && !contentType.contains("json")) {
                        throw LyricsFailure(LyricsIssue.PARSE_FAILED, "Lyrics provider returned a non-JSON response")
                    }
                    readResponse(connection.inputStream)
                }
                404 -> null
                429 -> {
                    if (address.contains("lrclib.net")) {
                        retryAfterUntil = parseRetryAfterUntil(connection.getHeaderField("Retry-After"))
                    }
                    throw LyricsFailure(LyricsIssue.RATE_LIMITED, "Lyrics provider is temporarily rate limited")
                }
                in 500..599 -> throw LyricsFailure(LyricsIssue.PROVIDER_UNAVAILABLE, "Lyrics provider is temporarily unavailable")
                else -> null
            }
        } catch (e: LyricsFailure) {
            throw e
        } catch (e: IOException) {
            throw LyricsFailure(LyricsIssue.NO_NETWORK, "Could not connect to lyrics provider", e)
        } finally {
            lastRequestAt = System.currentTimeMillis()
            connection.disconnect()
        }
    }

    private fun params(values: Map<String, String>) = values.entries.joinToString("&") { encode(it.key) + "=" + encode(it.value) }
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun readLimited(stream: InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            total += count
            if (total > MAX_LYRICS_BYTES) throw LyricsFailure(LyricsIssue.PARSE_FAILED, "Lyrics file exceeds the size limit")
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun readResponse(stream: InputStream): String = stream.bufferedReader(Charsets.UTF_8).use { reader ->
        val output = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            if (output.length + count > 2_000_000) {
                throw LyricsFailure(LyricsIssue.PARSE_FAILED, "Lyrics response exceeded the size limit")
            }
            output.append(buffer, 0, count)
        }
        output.toString()
    }
}

