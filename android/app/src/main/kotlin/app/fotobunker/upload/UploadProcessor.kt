package app.fotobunker.upload

import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.OptimiserInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

enum class ProcessOutcome {
    /** The item is done, a duplicate or failed for good: go on to the next one. */
    Finished,

    /** The server or network was not available: stop and try again later. */
    RetryLater,
}

/** Reports how far an upload got, so the address can be kept for a resume and the screen can show progress. */
interface UploadProgress {
    suspend fun onUrl(url: String)

    fun onBytes(bytes: Long)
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

/**
 * Takes one item through its steps: hash, ask the server, optimise, upload. Every step is saved, so an
 * item that is interrupted starts again from its last saved state.
 */
class UploadProcessor(
    private val queue: UploadDao,
    private val media: MediaAccess,
    private val lookup: MediaLookup,
    private val photoOptimiser: Optimiser,
    private val videoOptimiser: Optimiser,
    private val send: UploadSender,
) {
    suspend fun process(start: UploadItem): ProcessOutcome =
        coroutineScope {
            val reporter = ProgressReporter(this) { queue.updateProgress(start.id, it) }
            var item = if (start.status == UploadStatus.QUEUED) start else start.copy(status = UploadStatus.QUEUED)
            val advanced = AtomicBoolean(false)
            try {
                item = checkOnServer(item, reporter) { item = it } ?: return@coroutineScope ProcessOutcome.Finished
                upload(item, reporter, onAdvance = { advanced.set(true) }) { item = it }
                ProcessOutcome.Finished
            } catch (error: UploadRefused) {
                if (error.isChangedFile && !item.rehashed) {
                    // The file changed after it was hashed: hash it again, once, instead of failing.
                    save(item.withoutHash().copy(status = UploadStatus.QUEUED, progress = 0f, rehashed = true))
                } else {
                    save(item.copy(failure = error.reason).moveTo(UploadStatus.FAILED))
                }
                ProcessOutcome.Finished
            } catch (error: SourceUnavailableException) {
                save(item.copy(failure = FailureReason.SOURCE_UNAVAILABLE).moveTo(UploadStatus.FAILED))
                ProcessOutcome.Finished
            } catch (error: IOException) {
                // A local read that fails is not the network: this file fails, and the queue goes on with the next.
                save(item.copy(failure = FailureReason.SOURCE_UNAVAILABLE).moveTo(UploadStatus.FAILED))
                ProcessOutcome.Finished
            } catch (error: UploadUnavailable) {
                retryLater(item, advanced.get())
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
            val source = media.open(item.sourceUri)
            val context = currentCoroutineContext()
            // Checked at every piece, so cancelling stops the reading of a large file too.
            val hash =
                source.open(0).use { stream ->
                    Sha256Hasher.hex(stream) {
                        context.ensureActive()
                        reporter.report(it, source.length)
                    }
                }
            val details = media.inspect(item.sourceUri, item.kind)
            item =
                save(
                    item.copy(
                        sha256 = hash,
                        originalBytes = source.length,
                        takenAtMillis = details.takenAt.toEpochMilli(),
                        timezone = details.timezone,
                        width = details.width,
                        height = details.height,
                        durationMillis = details.durationMillis,
                        hdr = details.hdr,
                        latitude = details.latitude,
                        longitude = details.longitude,
                    ),
                )
            onItem(item)
        }
        val existing = lookup.existingMediaId(checkNotNull(item.sha256))
        if (statusAfterCheck(existing) != UploadStatus.DUPLICATE) return item
        save(item.moveTo(UploadStatus.DUPLICATE).copy(mediaId = existing, progress = 1f))
        return null
    }

    private suspend fun upload(
        checked: UploadItem,
        reporter: ProgressReporter,
        onAdvance: () -> Unit,
        onItem: (UploadItem) -> Unit,
    ) {
        var item = save(checked.moveTo(UploadStatus.OPTIMISING))
        onItem(item)
        val original = media.open(item.sourceUri)
        val context = currentCoroutineContext()
        val optimiser = if (item.kind == MediaKind.PHOTO) photoOptimiser else videoOptimiser
        val output = optimiser.optimise(OptimiserInput(original, item.mime)) { reporter.report(it) }
        try {
            // A new file cannot continue an upload of an earlier one, and has its own checksum.
            val sha =
                if (output.isOriginal) {
                    item.sha256
                } else {
                    output.source.open(0).use { stream ->
                        Sha256Hasher.hex(stream) { context.ensureActive() }
                    }
                }
            item =
                save(
                    item.copy(
                        optimisedBytes = output.source.length,
                        uploadSha256 = sha,
                        width = output.width ?: item.width,
                        height = output.height ?: item.height,
                        hdr = output.hdr ?: item.hdr,
                        uploadUrl = item.uploadUrl.takeIf { output.isOriginal },
                    ),
                )
            item = save(item.moveTo(UploadStatus.UPLOADING))
            onItem(item)
            val length = output.source.length
            val progress =
                object : UploadProgress {
                    override suspend fun onUrl(url: String) {
                        item = save(item.copy(uploadUrl = url))
                        onItem(item)
                    }

                    override fun onBytes(bytes: Long) {
                        if (bytes > 0) onAdvance()
                        reporter.report(bytes, length)
                    }
                }
            val result = send.send(item.copy(mime = output.mime), output.source, progress, output.preset)
            val mediaId =
                when (result) {
                    is UploadResult.Stored -> result.mediaId
                    is UploadResult.AlreadyOnServer -> result.mediaId
                }
            item = save(item.moveTo(UploadStatus.DONE).copy(mediaId = mediaId, uploadUrl = null, progress = 1f))
            onItem(item)
        } finally {
            output.cleanup()
        }
    }

    private suspend fun retryLater(
        item: UploadItem,
        advanced: Boolean,
    ): ProcessOutcome {
        // Bytes that got through show the network is working, so a drop after progress starts the count again.
        val attempts = if (advanced) 1 else item.attempts + 1
        val next =
            if (attempts >= MAX_ATTEMPTS) {
                item.copy(attempts = attempts, failure = FailureReason.TOO_MANY_RETRIES).moveTo(UploadStatus.FAILED)
            } else {
                item.copy(attempts = attempts, status = UploadStatus.QUEUED, progress = 0f)
            }
        save(next)
        return if (next.status == UploadStatus.FAILED) ProcessOutcome.Finished else ProcessOutcome.RetryLater
    }

    private suspend fun save(item: UploadItem): UploadItem = item.also { queue.update(it) }

    companion object {
        const val MAX_ATTEMPTS = 8
    }
}

/** Writes progress to the queue at most a few times a second, however fast bytes go out. */
@OptIn(FlowPreview::class)
private class ProgressReporter(
    scope: CoroutineScope,
    write: suspend (Float) -> Unit,
) {
    private val latest = MutableStateFlow(0f)
    private val job = scope.launch { latest.sample(SAMPLE_MILLIS).collect(write) }

    fun report(
        done: Long,
        total: Long,
    ) = report(if (total > 0) done.toFloat() / total else 0f)

    fun report(fraction: Float) {
        latest.value = fraction.coerceIn(0f, 1f)
    }

    fun stop() = job.cancel()

    private companion object {
        const val SAMPLE_MILLIS = 300L
    }
}
