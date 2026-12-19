package app.fotobunker.upload

import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.Optimiser
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

enum class ProcessOutcome {
    /** The item is done, a duplicate or failed for good: go on to the next one. */
    Finished,

    /** The server answered with an error for this item: leave it for a later run and go on with the next. */
    RetryLater,

    /** There was no connection at all: stop, the next items would only fail the same way. */
    NoConnection,
}

/** Reports how far an upload got, so the address can be kept for a resume and the screen can show progress. */
interface UploadProgress {
    suspend fun onUrl(url: String)

    fun onBytes(bytes: Long)

    /** The server itself said it holds [offset] bytes, as opposed to bytes that were only sent. */
    fun onConfirmed(offset: Long) {}
}

/** Sends the file to the server; [TusSender] is the real one. */
fun interface UploadSender {
    suspend fun send(
        item: UploadItem,
        source: ByteSource,
        progress: UploadProgress,
        /** The preset the file was optimised with; null when it is uploaded unchanged. */
        preset: String?,
    ): UploadResult
}

/** The kept file was deleted (the system clears the cache at any time) while it was being uploaded. */
private class OptimisedFileLost : Exception("The optimised file is gone")

/**
 * Takes one item through its steps: hash, ask the server, optimise, upload. Every step is saved, so an
 * item that is interrupted starts again from its last saved state, and an optimised file is kept until the item is
 * finished (see [OptimiseStep]).
 */
class UploadProcessor(
    private val queue: UploadDao,
    private val media: MediaAccess,
    private val lookup: MediaLookup,
    photoOptimiser: Optimiser,
    videoOptimiser: Optimiser,
    private val files: OptimisedFiles,
    presetName: suspend () -> String,
    private val send: UploadSender,
) {
    private val optimise = OptimiseStep(media, files, photoOptimiser, videoOptimiser, presetName) { save(it) }

    suspend fun process(start: UploadItem): ProcessOutcome =
        coroutineScope {
            val reporter = ProgressReporter(this) { queue.updateProgress(start.id, it) }
            var item = if (start.status == UploadStatus.QUEUED) start else start.copy(status = UploadStatus.QUEUED)
            // The furthest offset the server confirmed during this attempt.
            val confirmed = AtomicLong(0)
            try {
                item = checkOnServer(item, reporter) { item = it } ?: return@coroutineScope ProcessOutcome.Finished
                upload(item, reporter, confirmed) { item = it }
                ProcessOutcome.Finished
            } catch (error: UploadRefused) {
                if (error.isChangedFile && !item.rehashed) {
                    // The file changed after it was hashed: hash it again, once, instead of failing.
                    save(item.withoutHash().copy(status = UploadStatus.QUEUED, progress = 0f, rehashed = true))
                    files.delete(item.optimisedFile)
                } else {
                    settle(item.copy(failure = error.reason).moveTo(UploadStatus.FAILED))
                }
                ProcessOutcome.Finished
            } catch (error: SourceUnavailableException) {
                settle(item.copy(failure = FailureReason.SOURCE_UNAVAILABLE).moveTo(UploadStatus.FAILED))
                ProcessOutcome.Finished
            } catch (error: IOException) {
                // A local read that fails is not the network: this file fails, and the queue goes on with the next.
                settle(item.copy(failure = FailureReason.SOURCE_UNAVAILABLE).moveTo(UploadStatus.FAILED))
                ProcessOutcome.Finished
            } catch (error: UploadUnavailable) {
                retryLater(item, error, confirmed.get())
            } finally {
                reporter.stop()
            }
        }

    // Hashes the file (once) and asks the server; returns null when the item is finished as a duplicate.
    private suspend fun checkOnServer(
        queued: UploadItem,
        reporter: ProgressReporter,
        onItem: (UploadItem) -> Unit,
    ): UploadItem? {
        var item = save(queued.moveTo(UploadStatus.HASHING))
        onItem(item)
        if (item.sha256 == null) {
            item = save(hashOriginal(item, media, reporter))
            onItem(item)
        }
        val existing = lookup.existingMediaId(checkNotNull(item.sha256))
        if (statusAfterCheck(existing) != UploadStatus.DUPLICATE) return item
        settle(item.moveTo(UploadStatus.DUPLICATE).copy(mediaId = existing, progress = 1f))
        return null
    }

    private suspend fun upload(
        checked: UploadItem,
        reporter: ProgressReporter,
        confirmed: AtomicLong,
        onItem: (UploadItem) -> Unit,
    ) {
        var item = save(checked.moveTo(UploadStatus.OPTIMISING))
        onItem(item)
        val prepared = optimise.prepare(item) { reporter.report(it) }
        try {
            item = save(prepared.item.moveTo(UploadStatus.UPLOADING))
            onItem(item)
            val length = prepared.source.length
            val progress =
                object : UploadProgress {
                    override suspend fun onUrl(url: String) {
                        item = save(item.copy(uploadUrl = url))
                        onItem(item)
                    }

                    override fun onBytes(bytes: Long) = reporter.report(bytes, length)

                    override fun onConfirmed(offset: Long) {
                        confirmed.accumulateAndGet(offset, ::maxOf)
                    }
                }
            val result =
                try {
                    sendKeptFile(item, prepared, progress)
                } catch (error: OptimisedFileLost) {
                    // Not this item's fault: it is optimised again on its next turn.
                    item = save(optimise.drop(item).moveTo(UploadStatus.QUEUED))
                    onItem(item)
                    return
                }
            val mediaId =
                when (result) {
                    is UploadResult.Stored -> result.mediaId
                    is UploadResult.AlreadyOnServer -> result.mediaId
                }
            item = settle(item.moveTo(UploadStatus.DONE).copy(mediaId = mediaId, uploadUrl = null, progress = 1f))
            onItem(item)
        } finally {
            prepared.discard()
        }
    }

    // A file the system cleared reads as a lost connection; tell the two apart, as the item is not at fault.
    private suspend fun sendKeptFile(
        item: UploadItem,
        prepared: PreparedUpload,
        progress: UploadProgress,
    ): UploadResult =
        try {
            send.send(item.copy(mime = prepared.mime), prepared.source, progress, prepared.preset)
        } catch (error: UploadUnavailable) {
            if (item.optimisedFile != null && !optimise.isIntact(item)) throw OptimisedFileLost() else throw error
        } catch (error: IOException) {
            if (item.optimisedFile != null && !optimise.isIntact(item)) throw OptimisedFileLost() else throw error
        }

    private suspend fun retryLater(
        item: UploadItem,
        error: UploadUnavailable,
        confirmedOffset: Long,
    ): ProcessOutcome {
        val next = item.afterUnavailable(error, confirmedOffset)
        if (next.status == UploadStatus.FAILED) {
            settle(next)
            return ProcessOutcome.Finished
        }
        save(next)
        return if (error.connectionLost) ProcessOutcome.NoConnection else ProcessOutcome.RetryLater
    }

    // The item is finished or failed for good: its optimised file is no longer needed. The row is saved first.
    private suspend fun settle(item: UploadItem): UploadItem {
        val saved = save(item.withoutStoredFile())
        files.delete(item.optimisedFile)
        return saved
    }

    private suspend fun save(item: UploadItem): UploadItem = item.also { queue.update(it) }

    companion object {
        const val MAX_ATTEMPTS = 8
    }
}
