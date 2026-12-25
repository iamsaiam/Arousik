package com.aroet.arousik.data

enum class LyricsProvider(val key: String, val label: String) {
    AUTOMATIC("automatic", "Automatic"),
    LRCLIB("lrclib", "LRCLIB"),
    LRCMUX("lrcmux", "LRC-Mux"),
    LYRICS_OVH("lyrics_ovh", "lyrics.ovh");

    companion object {
        fun fromKey(key: String): LyricsProvider = entries.firstOrNull { it.key == key } ?: AUTOMATIC
    }
}

object LyricsProviderPlan {
    fun sources(provider: LyricsProvider): List<LyricsProvider> = when (provider) {
        LyricsProvider.AUTOMATIC -> listOf(LyricsProvider.LRCLIB, LyricsProvider.LRCMUX, LyricsProvider.LYRICS_OVH)
        else -> listOf(provider)
    }
}

enum class LyricsRightsState { UNKNOWN, AUTHORIZED, RESTRICTED }

data class LyricsProviderCompliance(
    val provider: LyricsProvider,
    val rights: LyricsRightsState,
    val attributionRequired: Boolean,
    val remoteCacheAllowed: Boolean,
    val reference: String
)

object LyricsProviderPolicies {
    val all: Map<LyricsProvider, LyricsProviderCompliance> = mapOf(
        LyricsProvider.LRCLIB to LyricsProviderCompliance(
            LyricsProvider.LRCLIB, LyricsRightsState.UNKNOWN, true, false, "https://lrclib.net/docs"
        ),
        LyricsProvider.LRCMUX to LyricsProviderCompliance(
            LyricsProvider.LRCMUX, LyricsRightsState.UNKNOWN, true, false, "https://lrcmux.dev/docs"
        ),
        LyricsProvider.LYRICS_OVH to LyricsProviderCompliance(
            LyricsProvider.LYRICS_OVH, LyricsRightsState.UNKNOWN, true, false, "https://github.com/NTag/lyrics.ovh"
        )
    )

    fun mayPersistRemoteLyrics(provider: LyricsProvider): Boolean =
        provider != LyricsProvider.AUTOMATIC && all[provider]?.let {
            it.rights == LyricsRightsState.AUTHORIZED && it.remoteCacheAllowed
        } == true

    fun isBlockedByPolicy(provider: LyricsProvider): Boolean =
        all[provider]?.rights == LyricsRightsState.RESTRICTED
}

