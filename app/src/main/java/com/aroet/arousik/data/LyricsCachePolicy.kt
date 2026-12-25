package com.aroet.arousik.data

internal object LyricsCachePolicy {
    const val NEGATIVE_TTL_MS = 120_000L
    private const val WORD_TTL_MS = 3 * 86_400_000L
    private const val SYNCED_TTL_MS = 7 * 86_400_000L
    private const val PLAIN_TTL_MS = 86_400_000L
    private val readableRemoteSources = setOf("lrclib", "lyricsovh", "deezer", "kugou", "ytmusic")

    fun lifetimeMs(document: LyricsDocument?): Long = when {
        document?.isWordSynced == true -> WORD_TTL_MS
        document?.isSynced == true || document?.isInstrumental == true -> SYNCED_TTL_MS
        document != null -> PLAIN_TTL_MS
        else -> 0L
    }

    fun isFresh(document: LyricsDocument?, ageMs: Long, forceRefresh: Boolean): Boolean =
        !forceRefresh && document != null && ageMs < lifetimeMs(document)

    fun isNegativeHit(ageMs: Long, forceRefresh: Boolean): Boolean =
        !forceRefresh && ageMs < NEGATIVE_TTL_MS

    fun mayWriteRemote(provider: LyricsProvider, document: LyricsDocument): Boolean =
        document.cacheAllowed && LyricsProviderPolicies.mayPersistRemoteLyrics(provider)

    fun mayReadRemoteCache(document: LyricsDocument): Boolean {
        val sourceId = document.sourceProvider.lowercase().filter { it.isLetterOrDigit() }
        if (sourceId.isNotBlank()) return sourceId in readableRemoteSources
        val label = document.source.substringBefore("·").trim().lowercase().filter { it.isLetterOrDigit() }
        return label == "lrclib" || label == "lyricsovh"
    }
}
