package app.fotobunker.albums

sealed interface AlbumNameCheck {
    data class Valid(
        val name: String,
    ) : AlbumNameCheck

    /** Nothing but spaces, or nothing at all. */
    data object Empty : AlbumNameCheck

    data object TooLong : AlbumNameCheck
}

private const val MAX_NAME_LENGTH = 100

/** The server wants 1 to 100 characters with a non-space in them; the name is trimmed first. */
fun checkAlbumName(raw: String): AlbumNameCheck {
    val name = raw.trim()
    return when {
        name.isEmpty() -> AlbumNameCheck.Empty
        name.length > MAX_NAME_LENGTH -> AlbumNameCheck.TooLong
        else -> AlbumNameCheck.Valid(name)
    }
}
