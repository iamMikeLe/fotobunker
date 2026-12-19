package app.fotobunker.upload

/** How the processing of one item ended, which tells the queue what to do next (see [Setback]). */
enum class ProcessOutcome {
    /** The item is done, a duplicate or failed for good, or is queued again to be hashed once more: go on. */
    Finished,

    /** The item failed (its attempt counts if it is the first of a row): leave it for a later run and go on. */
    ItemFailed,

    /** The connection dropped during the upload: stop, the next items would only fail the same way. */
    ConnectionDropped,

    /** The server cannot be used now: stop, and no item loses an attempt. */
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
