package app.fotobunker.navigation

import kotlinx.serialization.Serializable

// One type-safe route per screen. Every route is declared here so later features only fill in their own package.
@Serializable data object Library

@Serializable data object Upload

@Serializable data object Albums

@Serializable data class AlbumDetail(
    val albumId: String,
)

/** [albumId] is set when the viewer was opened from an album, so it pages through that album and not the library. */
@Serializable data class Viewer(
    val mediaId: String,
    val albumId: String? = null,
)

@Serializable data object Settings

@Serializable data object Trash

@Serializable data object Admin
