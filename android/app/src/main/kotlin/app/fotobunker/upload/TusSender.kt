package app.fotobunker.upload

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.MediaApi
import app.fotobunker.session.SessionStore
import kotlinx.serialization.SerializationException
import java.io.IOException

/** The signed-in server's address, without a trailing slash. */
private suspend fun SessionStore.serverAddress(): String = current()?.serverUrl?.trimEnd('/') ?: throw UploadUnavailable("Signed out", null)

/** Sends an item to the signed-in server with tus. */
class TusSender(
    private val uploader: TusUploader,
    private val store: SessionStore,
) : UploadSender {
    override suspend fun send(
        item: UploadItem,
        source: ByteSource,
        progress: UploadProgress,
        preset: String?,
    ): UploadResult {
        val request = UploadRequest(store.serverAddress(), checkNotNull(item.uploadSha256), uploadMetadata(item, preset))
        return uploader.upload(request, source, item.uploadUrl, progress::onUrl, progress::onBytes, progress::onConfirmed)
    }
}

/**
 * Asks the signed-in server whether it already has a file (`checkMedia`). Only a 200 with a readable body is an
 * answer; anything else (no answer, another status including 3xx and 4xx, a page that is not JSON) throws
 * [UploadUnavailable]: the server cannot be used now. A lookup never refuses a file.
 */
class ApiMediaLookup(
    private val factory: ApiClientFactory,
    private val store: SessionStore,
) : MediaLookup {
    override suspend fun existingMediaId(sha256: String): String? {
        val api = factory.create(store.serverAddress(), MediaApi::class.java)
        val reply =
            try {
                api.checkMedia(sha256)
            } catch (error: IOException) {
                throw UploadUnavailable("The server could not be reached", error)
            } catch (error: SerializationException) {
                throw UploadUnavailable("The server answered with something unexpected", error)
            } catch (error: IllegalArgumentException) {
                throw UploadUnavailable("The server answered with something unexpected", error)
            }
        if (reply.code() != HTTP_OK) throw UploadUnavailable("The server answered ${reply.code()} to the check", null, reply.code())
        val body = reply.body() ?: throw UploadUnavailable("The server answered the check with nothing", null)
        return body.mediaId?.toString()
    }

    private companion object {
        const val HTTP_OK = 200
    }
}
