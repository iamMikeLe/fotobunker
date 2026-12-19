package app.fotobunker.upload

/** How the processing of one item ended, which tells the queue what to do next (see [Setback]). */
enum class ProcessOutcome {
    /** The item is done, a duplicate or failed for good, or is queued again to be hashed once more: go on. */
    Finished,

    /** The item failed and lost an attempt: leave it for a later run and go on. */
    ItemFailed,

    /** The item failed but lost no attempt (its upload got further than ever before): leave it and go on. */
    ItemFailedFree,

    /** The check on the server gave no usable answer: stop, and nobody loses an attempt. */
    ServerUnavailable,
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
