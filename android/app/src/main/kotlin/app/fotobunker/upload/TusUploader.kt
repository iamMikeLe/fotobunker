package app.fotobunker.upload

/** What to upload and where; [sha256] is the checksum of the bytes being sent. */
data class UploadRequest(
    val serverUrl: String,
    val sha256: String,
    val metadata: Map<String, String>,
)

sealed interface UploadResult {
    /** The server stored the file; [mediaId] is its id, from the `Media-Id` header or, failing that, `GET /media/check`. */
    data class Stored(
        val mediaId: String,
    ) : UploadResult

    /** The upload was gone, but the server already has this file. */
    data class AlreadyOnServer(
        val mediaId: String,
    ) : UploadResult
}

/**
 * Asks the server whether this user already has a file (`GET /media/check`). Throws [UploadUnavailable] when the
 * server gives no usable answer, and never [UploadRefused]: a lookup cannot refuse a file.
 */
fun interface MediaLookup {
    suspend fun existingMediaId(sha256: String): String?
}

/** Asks the lookup, and turns a refusal into "unusable": a refusal here means the server in front of it is not answering properly. */
internal suspend fun MediaLookup.lookUp(sha256: String): String? =
    try {
        existingMediaId(sha256)
    } catch (error: UploadRefused) {
        throw UploadUnavailable("The check on the server was refused", error, error.status)
    }

/**
 * Sends one file with tus, continuing from the server's offset. It resumes an upload it started before
 * (the address is passed in), asks for the offset again after a 409, and checks `GET /media/check` when the
 * server no longer knows the upload.
 */
class TusUploader(
    private val client: TusClient,
    private val lookup: MediaLookup,
    private val chunkBytes: Int = CHUNK_BYTES,
) {
    /**
     * [savedUrl] is the address of an earlier attempt, if there is one; [onUrl] receives every new address so it can
     * be kept. [onProgress] gets the bytes sent so far and [onConfirmed] the offsets the server itself reported (where
     * it stood when the upload resumed, and after each chunk it accepted). Throws [UploadRefused] or [UploadUnavailable].
     */
    suspend fun upload(
        request: UploadRequest,
        source: ByteSource,
        savedUrl: String?,
        onUrl: suspend (String) -> Unit,
        onProgress: (Long) -> Unit,
        onConfirmed: (Long) -> Unit = {},
    ): UploadResult {
        // Only the id is kept from a saved address: it is always rebuilt on the server the person is signed in to.
        val savedId = savedUrl?.trimEnd('/')?.substringAfterLast('/')
        var url = savedId?.takeIf(::isUploadId)?.let { "${request.serverUrl}$UPLOADS_PATH/$it" }
        // A saved address that is not an upload id is treated like one the server lost.
        if (savedId != null && url == null) lookup.lookUp(request.sha256)?.let { return UploadResult.AlreadyOnServer(it) }
        repeat(MAX_STARTS) {
            // A new upload starts at 0; one from an earlier attempt asks the server where it stands.
            val created = if (url == null) client.create(request.serverUrl, source.length, request.metadata).also { onUrl(it) } else null
            val current = created ?: checkNotNull(url)
            when (val transfer = transfer(current, source, startOffset = if (created != null) 0L else null, onProgress, onConfirmed)) {
                is Transfer.Complete -> return UploadResult.Stored(transfer.mediaId ?: confirmedStored(request))
                Transfer.Gone -> {
                    lookup.lookUp(request.sha256)?.let { return UploadResult.AlreadyOnServer(it) }
                    url = null
                }
            }
        }
        throw UploadUnavailable("The server keeps losing the upload", null)
    }

    // The last chunk was accepted but the answer has no Media-Id: only the server's own word says the file is stored.
    private suspend fun confirmedStored(request: UploadRequest): String =
        lookup.lookUp(request.sha256) ?: throw UploadUnavailable("The server did not confirm that it stored the file", null)

    private sealed interface Transfer {
        data class Complete(
            val mediaId: String?,
        ) : Transfer

        data object Gone : Transfer
    }

    private suspend fun transfer(
        url: String,
        source: ByteSource,
        startOffset: Long?,
        onProgress: (Long) -> Unit,
        onConfirmed: (Long) -> Unit,
    ): Transfer {
        var offset = startOffset ?: client.offset(url) ?: return Transfer.Gone
        onConfirmed(offset)
        var conflicts = 0
        while (true) {
            onProgress(offset)
            val count = minOf(chunkBytes.toLong(), source.length - offset)
            when (val result = client.patch(url, offset, source, count, onProgress)) {
                is ChunkResult.Accepted -> {
                    offset = result.offset
                    onConfirmed(offset)
                    if (offset >= source.length) return Transfer.Complete(result.mediaId)
                }
                ChunkResult.OffsetConflict -> {
                    if (++conflicts > MAX_CONFLICTS) throw UploadUnavailable("The server and the phone disagree about the offset", null)
                    offset = client.offset(url) ?: return Transfer.Gone
                    onConfirmed(offset)
                }
                ChunkResult.Gone -> return Transfer.Gone
            }
        }
    }

    companion object {
        const val CHUNK_BYTES = 8 * 1024 * 1024
        private const val UPLOADS_PATH = "/api/v1/uploads"
        private const val MAX_STARTS = 2
        private const val MAX_CONFLICTS = 5
    }
}
