package app.fotobunker.upload

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Lets the worker hold the queue while it processes one item, and a switch to another account wait for it, so
 * an item is never sent after the next account's session is in place.
 *
 * Lock order: the item guard is always taken before the [UploadQueueLock], never the other way round.
 */
class UploadItemGuard {
    private val mutex = Mutex()

    suspend fun <T> hold(block: suspend () -> T): T = mutex.withLock { block() }
}

/**
 * A short lock for writes to the queue: queuing picked files, a camera scan and its bookmark, and clearing for
 * another account. It is never held while a file is processed, so picks do not wait for a long upload.
 *
 * Lock order: taken after the [UploadItemGuard] when both are needed, never before it.
 */
class UploadQueueLock {
    private val mutex = Mutex()

    suspend fun <T> hold(block: suspend () -> T): T = mutex.withLock { block() }
}
