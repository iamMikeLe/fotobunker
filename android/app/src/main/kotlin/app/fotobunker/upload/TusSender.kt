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

/** Asks the signed-in server whether it already has a file (`checkMedia`). */
class ApiMediaLookup(
    private val factory: ApiClientFactory,
    private val store: SessionStore,
) : MediaLookup {
    override suspend fun existingMediaId(sha256: String): String? {
        val api = factory.create(store.serverAddress(), MediaApi::class.java)
        try {
            val reply = api.checkMedia(sha256)
            if (!reply.isSuccessful) throw failureFor(reply.code(), reply.errorBody()?.string().orEmpty())
            return reply.body()?.mediaId?.toString()
        } catch (error: IOException) {
            throw UploadUnavailable("The server could not be reached", error)
        } catch (error: SerializationException) {
            throw UploadUnavailable("The server answered with something unexpected", error)
        }
    }
}
