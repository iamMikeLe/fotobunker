package app.fotobunker.viewer

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.MediaApi
import app.fotobunker.library.LibraryRequestException
import app.fotobunker.session.SessionStore
import java.io.IOException
import java.util.UUID

/** What the viewer asks of the server besides the images and videos themselves. */
interface ViewerGateway {
    suspend fun serverAddress(): String

    /** Moves the item to the trash; an item the server no longer has counts as deleted. Throws [IOException] otherwise. */
    suspend fun delete(id: String)
}

class ViewerRepository(
    private val factory: ApiClientFactory,
    private val store: SessionStore,
) : ViewerGateway {
    override suspend fun serverAddress(): String = store.current()?.serverUrl?.trimEnd('/') ?: throw IOException("Signed out")

    override suspend fun delete(id: String) {
        val reply = factory.create(serverAddress(), MediaApi::class.java).deleteMedia(UUID.fromString(id))
        if (!reply.isSuccessful && reply.code() != NOT_FOUND) throw LibraryRequestException(reply.code())
    }

    private companion object {
        const val NOT_FOUND = 404
    }
}
