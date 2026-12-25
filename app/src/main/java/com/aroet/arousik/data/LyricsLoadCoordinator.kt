package com.aroet.arousik.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Shares an in-flight lookup for the same track without tying waiting callers to its scope. */
internal class LyricsLoadCoordinator {
    private val mutex = Mutex()
    private val inFlight = mutableMapOf<String, CompletableDeferred<Any?>>()

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> run(key: String, work: suspend () -> T): T {
        val (shared, owner) = mutex.withLock {
            val existing = inFlight[key]
            if (existing != null) existing to false
            else CompletableDeferred<Any?>().also { inFlight[key] = it } to true
        }
        if (!owner) return shared.await() as T
        try {
            val result = work()
            shared.complete(result)
            return result
        } catch (error: Throwable) {
            shared.completeExceptionally(error)
            throw error
        } finally {
            mutex.withLock {
                if (inFlight[key] === shared) inFlight.remove(key)
            }
        }
    }
}
