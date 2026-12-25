package com.aroet.arousik.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsLoadCoordinatorTest {
    @Test fun identicalConcurrentLookupsShareOneResult() = runBlocking {
        val coordinator = LyricsLoadCoordinator()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<String>()
        var workCount = 0

        val first = async {
            coordinator.run("same-track") {
                workCount++
                started.complete(Unit)
                release.await()
            }
        }
        started.await()
        val second = async {
            coordinator.run("same-track") {
                workCount++
                "duplicate"
            }
        }
        yield()
        assertEquals(1, workCount)
        release.complete("shared lyrics")
        assertEquals("shared lyrics", first.await())
        assertEquals("shared lyrics", second.await())
        assertEquals(1, workCount)
    }

    @Test fun failedLookupCanBeRetried() = runBlocking {
        val coordinator = LyricsLoadCoordinator()
        runCatching { coordinator.run("track") { error("network failure") } }
        assertEquals("retry", coordinator.run("track") { "retry" })
    }
}
