package app.fotobunker.albums

import app.fotobunker.library.LibraryRequestException
import kotlinx.serialization.SerializationException
import java.io.IOException

/** Why an album action failed, in terms the screen can explain. */
enum class AlbumFailure {
    /** The album, or one of the photos, is no longer there. */
    NotFound,

    /** The server refused the name. */
    Invalid,

    /** The server could not be reached. */
    Network,

    Server,
}

fun albumFailure(error: Throwable): AlbumFailure =
    when {
        error is LibraryRequestException && error.statusCode == 404 -> AlbumFailure.NotFound
        error is LibraryRequestException && error.statusCode == 400 -> AlbumFailure.Invalid
        error is LibraryRequestException -> AlbumFailure.Server
        error is IOException -> AlbumFailure.Network
        else -> AlbumFailure.Server
    }

/** Runs one album call and keeps a network or server failure as a result, so a screen can show it. */
suspend fun <T> albumCall(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (error: IOException) {
        Result.failure(error)
    } catch (error: SerializationException) {
        Result.failure(error)
    }
