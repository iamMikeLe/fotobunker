package app.fotobunker.upload

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import java.io.EOFException
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/** What the server said about a chunk. */
sealed interface ChunkResult {
    data class Accepted(
        val offset: Long,
        val mediaId: String?,
    ) : ChunkResult

    /** The chunk did not start where the server's offset is; ask for the offset and go on from there. */
    data object OffsetConflict : ChunkResult

    data object Gone : ChunkResult
}

/**
 * The tus 1.0 calls the server supports (create, offset, chunk), on OkHttp. The calls block a thread from
 * `Dispatchers.IO`, not one of OkHttp's own, so the token refresh in the authenticator never waits on
 * the dispatcher. A coroutine that is cancelled cancels the call.
 */
class TusClient(
    private val client: OkHttpClient,
    /** The last chunk is answered only after the server has checked the whole file, so that call may take long. */
    private val finalChunkReadTimeoutMillis: Long = FINAL_CHUNK_READ_TIMEOUT_MILLIS,
) {
    /** Starts an upload and returns its address on the signed-in server. */
    suspend fun create(
        serverUrl: String,
        length: Long,
        metadata: Map<String, String>,
    ): String {
        val encoded =
            metadata.entries.joinToString(
                ",",
            ) { (key, value) -> "$key ${Base64.getEncoder().encodeToString(value.toByteArray())}" }
        val request =
            tusRequest("$serverUrl$UPLOADS_PATH")
                .header("Upload-Length", length.toString())
                .header("Upload-Metadata", encoded)
                .post(ByteArray(0).toRequestBody())
                .build()
        return call(request) { reply ->
            if (reply.code != HTTP_CREATED) throw failureFor(reply.code, reply.body.string())
            val id = reply.header("Location")?.trimEnd('/')?.substringAfterLast('/')
            if (id == null || !isUploadId(id)) throw UploadUnavailable("The server did not say where the upload is", null)
            "$serverUrl$UPLOADS_PATH/$id"
        }
    }

    /** The bytes the server holds, or null when the upload no longer exists. */
    suspend fun offset(uploadUrl: String): Long? =
        call(tusRequest(uploadUrl).head().build()) { reply ->
            when {
                reply.code in GONE_CODES -> null
                reply.code != HTTP_OK -> throw failureFor(reply.code, reply.body.string())
                else ->
                    reply.header("Upload-Offset")?.toLongOrNull()
                        ?: throw UploadUnavailable("The server did not report an offset", null)
            }
        }

    /** Sends [count] bytes of [source] starting at [offset]; [onOffset] reports the offset as bytes go out. */
    suspend fun patch(
        uploadUrl: String,
        offset: Long,
        source: ByteSource,
        count: Long,
        onOffset: (Long) -> Unit,
    ): ChunkResult {
        val request =
            tusRequest(uploadUrl)
                .header("Upload-Offset", offset.toString())
                .patch(ChunkBody(source, offset, count, onOffset))
                .build()
        val isFinal = offset + count >= source.length
        return call(request, if (isFinal) finalChunkReadTimeoutMillis else null) { reply ->
            when {
                reply.code == HTTP_CONFLICT -> ChunkResult.OffsetConflict
                reply.code in GONE_CODES -> ChunkResult.Gone
                reply.code != HTTP_NO_CONTENT -> throw failureFor(reply.code, reply.body.string())
                else ->
                    ChunkResult.Accepted(
                        offset =
                            reply.header("Upload-Offset")?.toLongOrNull()
                                ?: throw UploadUnavailable("The server did not report an offset", null),
                        mediaId = reply.header("Media-Id"),
                    )
            }
        }
    }

    private fun tusRequest(url: String) = Request.Builder().url(url).header("Tus-Resumable", TUS_VERSION)

    private suspend fun <T> call(
        request: Request,
        readTimeoutMillis: Long? = null,
        handle: (Response) -> T,
    ): T =
        coroutineScope {
            val timed = readTimeoutMillis?.let { client.newBuilder().readTimeout(it, TimeUnit.MILLISECONDS).build() } ?: client
            val call = timed.newCall(request)
            val watcher =
                launch {
                    try {
                        awaitCancellation()
                    } finally {
                        call.cancel()
                    }
                }
            try {
                withContext(Dispatchers.IO) { call.execute().use(handle) }
            } catch (error: IOException) {
                if (!isActive) throw CancellationException("The upload was stopped", error)
                if (generateSequence<Throwable>(error) { it.cause }.any { it is SourceReadFailure }) {
                    throw SourceUnavailableException("The file could not be read", error)
                }
                throw UploadUnavailable("The server could not be reached", error)
            } finally {
                watcher.cancel()
            }
        }

    /** Streams part of the file; it can be written again, which a retry after a token refresh needs. */
    private class ChunkBody(
        private val source: ByteSource,
        private val offset: Long,
        private val count: Long,
        private val onOffset: (Long) -> Unit,
    ) : RequestBody() {
        override fun contentType() = CONTENT_TYPE

        override fun contentLength() = count

        override fun writeTo(sink: BufferedSink) {
            var remaining = count
            val opened = failingAsLocal { source.open(offset) }
            opened.use { stream ->
                val bytes = stream.source()
                while (remaining > 0) {
                    val read = failingAsLocal { bytes.read(sink.buffer, minOf(remaining, PIECE_BYTES)) }
                    if (read < 0) throw SourceReadFailure(EOFException("The file is shorter than it was"))
                    remaining -= read
                    sink.emitCompleteSegments()
                    onOffset(offset + count - remaining)
                }
            }
        }
    }

    private companion object {
        const val UPLOADS_PATH = "/api/v1/uploads"
        const val FINAL_CHUNK_READ_TIMEOUT_MILLIS = 10 * 60 * 1000L
        const val TUS_VERSION = "1.0.0"
        const val PIECE_BYTES = 64L * 1024
        const val HTTP_OK = 200
        const val HTTP_CREATED = 201
        const val HTTP_NO_CONTENT = 204
        const val HTTP_CONFLICT = 409
        val GONE_CODES = setOf(404, 410)
        val CONTENT_TYPE = "application/offset+octet-stream".toMediaType()
    }
}

/** Reading the file that is being sent failed: a problem of the file, not of the network. */
private class SourceReadFailure(
    cause: IOException,
) : IOException(cause)

// Only the file is read where this is used; what goes out to the server is written by OkHttp.
private inline fun <T> failingAsLocal(read: () -> T): T =
    try {
        read()
    } catch (error: IOException) {
        throw SourceReadFailure(error)
    }

private val UPLOAD_ID = Regex("^[0-9a-f]{32}$")

/** The server's upload ids are 32 lowercase hex digits; anything else never goes into a URL. */
internal fun isUploadId(id: String): Boolean = UPLOAD_ID.matches(id)
