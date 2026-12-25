package com.aroet.arousik.data

import org.junit.Assert.*
import org.junit.Test

class LyricsProviderTest {
    @Test fun automaticUsesPrimaryThenAggregatorThenPlainFallback() {
        assertEquals(
            listOf(LyricsProvider.LRCLIB, LyricsProvider.LRCMUX, LyricsProvider.LYRICS_OVH),
            LyricsProviderPlan.sources(LyricsProvider.AUTOMATIC)
        )
    }

    @Test fun manualProviderSelectionNeverSilentlyFallsThrough() {
        for (provider in listOf(LyricsProvider.LRCLIB, LyricsProvider.LRCMUX, LyricsProvider.LYRICS_OVH)) {
            assertEquals(listOf(provider), LyricsProviderPlan.sources(provider))
        }
    }

    @Test fun unknownLegacyProviderPreferenceResetsToAutomatic() {
        assertEquals(LyricsProvider.AUTOMATIC, LyricsProvider.fromKey("old_provider"))
        assertEquals(LyricsProvider.AUTOMATIC, LyricsProvider.fromKey("invalid"))
    }

    @Test fun noProviderIsAssumedCommerciallyLicensed() {
        assertTrue(LyricsProviderPolicies.all.values.all { it.rights == LyricsRightsState.UNKNOWN })
        assertTrue(LyricsProviderPolicies.all.values.none { it.remoteCacheAllowed })
        assertFalse(LyricsProviderPolicies.mayPersistRemoteLyrics(LyricsProvider.AUTOMATIC))
        assertFalse(LyricsProviderPolicies.mayPersistRemoteLyrics(LyricsProvider.LRCLIB))
    }

    @Test fun lrcMuxWordTimingAndAttributionAreParsed() {
        val query = LyricsQuery("Example Track", "Example Artist", "Example Album", 180_000)
        val payload = LrcMuxPayload(
            title = "Example Track", artist = "Example Artist", album = "Example Album",
            durationSeconds = 180.0, isrc = "USAAA0000001", level = "word",
            sourceId = "kugou", sourceName = "KuGou", sourceUrl = "https://lyrics.example/song",
            lines = listOf(LrcMuxLine("Hello world", 1000, 2000,
                listOf(LrcMuxWord("Hello ", 1000, 1500), LrcMuxWord("world", 1500, 2000))))
        )
        val doc = requireNotNull(LrcMuxProvider.parsePayload(query, payload))
        assertEquals(LyricsMode.WORD_SYNC, doc.mode)
        assertEquals("LRC-Mux · KuGou", doc.source)
        assertEquals(1000L, doc.lines.single().words.first().startMs)
        assertEquals("Hello ", doc.lines.single().words.first().text)
        assertFalse(doc.cacheAllowed)
    }

    @Test fun lrcMuxRejectsDifferentTrackIdentity() {
        val query = LyricsQuery("Example Track", "Example Artist", "Example Album", 180_000)
        val payload = LrcMuxPayload(
            title = "Completely Different Song", artist = "Example Artist", album = "Example Album",
            durationSeconds = 180.0, level = "word",
            lines = listOf(LrcMuxLine("Different text", 1000,
                words = listOf(LrcMuxWord("Different text", 1000, 2000))))
        )
        assertNull(LrcMuxProvider.parsePayload(query, payload))
    }

    @Test fun lrcMuxRejectsSourcesOutsideTheConfiguredAllowList() {
        val query = LyricsQuery("Example Track", "Example Artist", "", 180_000)
        val payload = LrcMuxPayload(
            title = "Example Track", artist = "Example Artist", durationSeconds = 180.0,
            sourceId = "unconfigured-provider", sourceName = "Unknown",
            lines = listOf(LrcMuxLine("One line", 1000))
        )
        assertNull(LrcMuxProvider.parsePayload(query, payload))
    }

    @Test fun lrcMuxRequestUsesOnlyTheConfiguredUpstreamAllowList() {
        val query = LyricsQuery("Example Track", "Example Artist", "Example Album", 180_000)
        val rawQuery = java.net.URI(requireNotNull(LrcMuxProvider.buildRequestUrl(query))).rawQuery
        val params = rawQuery.split('&').associate { entry ->
            val parts = entry.split('=', limit = 2)
            java.net.URLDecoder.decode(parts[0], "UTF-8") to java.net.URLDecoder.decode(parts[1], "UTF-8")
        }

        assertEquals("deezer,kugou,ytmusic", params["sources"])
    }

    @Test fun lrcMuxDegradesToLineSyncWhenWordsAreInvalid() {
        val query = LyricsQuery("Example Track", "Example Artist", "", 180_000)
        val payload = LrcMuxPayload(
            title = "Example Track", artist = "Example Artist", durationSeconds = 180.0,
            level = "word", sourceId = "ytmusic", sourceName = "YouTube Music",
            lines = listOf(LrcMuxLine("One line", 1000, 2000,
                listOf(LrcMuxWord("wrong", 1000, 2000))))
        )
        val doc = requireNotNull(LrcMuxProvider.parsePayload(query, payload))
        assertEquals(LyricsMode.LINE_SYNC, doc.mode)
        assertTrue(doc.diagnostics.isNotEmpty())
    }
}

