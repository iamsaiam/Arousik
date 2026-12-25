package com.aroet.arousik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsCachePolicyTest {
    @Test fun syncedAndPlainCacheExpiryDependsOnPrecision() {
        val word = LyricsDocument(listOf(LyricLine(0, "word", words = listOf(LyricWord("word", 0)))), true)
        val line = LyricsDocument(listOf(LyricLine(0, "line")), true)
        val plain = LyricsDocument(listOf(LyricLine(-1, "plain")), false)
        val instrumental = LyricsDocument(emptyList(), false, isInstrumental = true)
        assertEquals(3 * 86_400_000L, LyricsCachePolicy.lifetimeMs(word))
        assertEquals(7 * 86_400_000L, LyricsCachePolicy.lifetimeMs(line))
        assertEquals(86_400_000L, LyricsCachePolicy.lifetimeMs(plain))
        assertEquals(7 * 86_400_000L, LyricsCachePolicy.lifetimeMs(instrumental))
    }

    @Test fun cacheHitUsesFreshnessAndExplicitRefreshBypassesIt() {
        val document = LyricsDocument(listOf(LyricLine(0, "plain")), false)
        assertTrue(LyricsCachePolicy.isFresh(document, 10_000L, forceRefresh = false))
        assertFalse(LyricsCachePolicy.isFresh(document, 86_400_000L, forceRefresh = false))
        assertFalse(LyricsCachePolicy.isFresh(document, 10_000L, forceRefresh = true))
    }

    @Test fun negativeCacheExpiresAndForceRefreshBypassesIt() {
        assertTrue(LyricsCachePolicy.isNegativeHit(60_000L, forceRefresh = false))
        assertFalse(LyricsCachePolicy.isNegativeHit(120_000L, forceRefresh = false))
        assertFalse(LyricsCachePolicy.isNegativeHit(1_000L, forceRefresh = true))
    }

    @Test fun unknownProviderRightsNeverAuthorizeRemoteDiskWrites() {
        val remote = LyricsDocument(listOf(LyricLine(0, "remote")), false, sourceProvider = "lrclib")
        for (provider in listOf(LyricsProvider.AUTOMATIC, LyricsProvider.LRCLIB, LyricsProvider.LRCMUX, LyricsProvider.LYRICS_OVH)) {
            assertFalse(LyricsCachePolicy.mayWriteRemote(provider, remote))
        }
    }

    @Test fun legacyRemoteCacheRequiresARecognizedSource() {
        assertTrue(LyricsCachePolicy.mayReadRemoteCache(LyricsDocument(emptyList(), false, sourceProvider = "lrclib")))
        assertTrue(LyricsCachePolicy.mayReadRemoteCache(LyricsDocument(emptyList(), false, sourceProvider = "kugou")))
        assertTrue(LyricsCachePolicy.mayReadRemoteCache(LyricsDocument(emptyList(), false, source = "LRCLIB")))
        assertFalse(LyricsCachePolicy.mayReadRemoteCache(LyricsDocument(emptyList(), false, sourceProvider = "unrecognized")))
        assertFalse(LyricsCachePolicy.mayReadRemoteCache(LyricsDocument(emptyList(), false, source = "Unrecognized source")))
    }
}
