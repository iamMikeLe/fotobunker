package app.fotobunker.upload

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Lets the worker hold the queue while it processes one item, and a switch to another account wait for it, so
 * an item is never sent after the next account's session is in place.
 */
class UploadItemGuard {
    private val mutex = Mutex()

    suspend fun <T> hold(block: suspend () -> T): T = mutex.withLock { block() }
}
