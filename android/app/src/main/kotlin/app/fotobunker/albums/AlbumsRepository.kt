package app.fotobunker.albums

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.AlbumsApi
import app.fotobunker.api.generated.model.AddMediaToAlbumRequest
import app.fotobunker.api.generated.model.Album
import app.fotobunker.api.generated.model.CreateAlbumRequest
import app.fotobunker.api.generated.model.RemoveMediaFromAlbumRequest
import app.fotobunker.api.generated.model.UpdateAlbumRequest
import app.fotobunker.library.LibraryRequestException
import app.fotobunker.library.TimelinePage
import app.fotobunker.library.toTimelineItem
import app.fotobunker.session.SessionStore
import retrofit2.Response
import java.io.IOException
import java.util.UUID

data class AlbumSummary(
    val id: String,
    val name: String,
    val coverMediaId: String?,
    val mediaCount: Int,
)

/** The most ids one add or remove request takes. */
const val ALBUM_BATCH_SIZE = 500

/** Reads and changes the signed-in person's albums on the server. Failures are [LibraryRequestException] or [IOException]. */
class AlbumsRepository(
    private val factory: ApiClientFactory,
    private val store: SessionStore,
) {
    suspend fun serverAddress(): String = store.current()?.serverUrl?.trimEnd('/') ?: throw IOException("Signed out")

    private suspend fun api() = factory.create(serverAddress(), AlbumsApi::class.java)

    suspend fun list(): List<AlbumSummary> =
        api()
            .listAlbums()
            .requireBody()
            .albums
            .map(::toSummary)

    suspend fun get(albumId: String): AlbumSummary = toSummary(api().getAlbum(UUID.fromString(albumId)).requireBody())

    suspend fun create(name: String): AlbumSummary = toSummary(api().createAlbum(CreateAlbumRequest(name)).requireBody())

    suspend fun rename(
        albumId: String,
        name: String,
    ): AlbumSummary = toSummary(api().updateAlbum(UUID.fromString(albumId), UpdateAlbumRequest(name = name)).requireBody())

    suspend fun setCover(
        albumId: String,
        mediaId: String,
    ): AlbumSummary =
        toSummary(api().updateAlbum(UUID.fromString(albumId), UpdateAlbumRequest(coverMediaId = UUID.fromString(mediaId))).requireBody())

    suspend fun delete(albumId: String) {
        api().deleteAlbum(UUID.fromString(albumId)).check()
    }

    suspend fun page(
        albumId: String,
        cursor: String?,
        limit: Int,
    ): TimelinePage {
        val body = api().listAlbumMedia(UUID.fromString(albumId), cursor, limit).requireBody()
        return TimelinePage(body.items.map { it.toTimelineItem() }, body.nextCursor)
    }

    /** Adds in batches of [ALBUM_BATCH_SIZE]. The server answers 404 for a whole batch if one id is not the person's. */
    suspend fun addMedia(
        albumId: String,
        mediaIds: List<String>,
    ) {
        val api = api()
        mediaIds.chunked(ALBUM_BATCH_SIZE).forEach { batch ->
            api.addMediaToAlbum(UUID.fromString(albumId), AddMediaToAlbumRequest(batch.map(UUID::fromString))).check()
        }
    }

    /** Removes in batches of [ALBUM_BATCH_SIZE]; the items stay in the library. Ids not in the album are ignored. */
    suspend fun removeManyMedia(
        albumId: String,
        mediaIds: List<String>,
    ) {
        val api = api()
        mediaIds.chunked(ALBUM_BATCH_SIZE).forEach { batch ->
            api.removeManyMediaFromAlbum(UUID.fromString(albumId), RemoveMediaFromAlbumRequest(batch.map(UUID::fromString))).check()
        }
    }

    suspend fun removeMedia(
        albumId: String,
        mediaId: String,
    ) {
        api().removeMediaFromAlbum(UUID.fromString(albumId), UUID.fromString(mediaId)).check()
    }

    private fun toSummary(album: Album) = AlbumSummary(album.id.toString(), album.name, album.coverMediaId?.toString(), album.mediaCount)

    private fun <T> Response<T>.requireBody(): T {
        val body = body()
        if (!isSuccessful || body == null) throw LibraryRequestException(code())
        return body
    }

    private fun Response<Unit>.check() {
        if (!isSuccessful) throw LibraryRequestException(code())
    }
}
