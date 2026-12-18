package app.fotobunker.upload

import java.time.Instant

/** What the queue shows and decides on before any bytes are read. */
data class MediaDescription(
    val displayName: String,
    val mime: String,
    val bytes: Long,
)

/** What the server wants to know about a file; read from EXIF or the media database. */
data class MediaDetails(
    /** A real instant: the time the file was taken, never local time read as UTC. */
    val takenAt: Instant,
    val timezone: String? = null,
    val width: Int,
    val height: Int,
    val durationMillis: Long? = null,
    val hdr: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/** The source file is gone, or its access ended (a picker grant lasts until the phone restarts). */
class SourceUnavailableException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** Reads photos and videos by their URI. */
interface MediaAccess {
    /**
     * The media library original of a file the person picked, or [uri] itself when it cannot be found for sure. The
     * photo picker hands out a copy without location, so the original is looked up by size, type and pixel size, and the bytes are compared; see
     * [PickedOriginalChooser].
     */
    fun resolvePicked(uri: String): String = uri

    /** Name, type and size; throws [SourceUnavailableException] when the file cannot be read. */
    fun describe(uri: String): MediaDescription

    fun open(uri: String): ByteSource

    /** False when the bytes [open] gives are a copy with the location removed, not the original file. */
    fun readsOriginal(uri: String): Boolean = true

    /** Asks to keep read access to a picked file after the app is closed; best effort, may do nothing. */
    fun keepAccess(uri: String) = Unit

    fun inspect(
        uri: String,
        kind: MediaKind,
    ): MediaDetails
}
