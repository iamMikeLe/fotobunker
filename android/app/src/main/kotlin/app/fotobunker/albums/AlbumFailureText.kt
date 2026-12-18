package app.fotobunker.albums

import androidx.annotation.StringRes
import app.fotobunker.R

@StringRes
fun AlbumFailure.messageRes(): Int =
    when (this) {
        AlbumFailure.NotFound -> R.string.album_failure_not_found
        AlbumFailure.Invalid -> R.string.album_failure_invalid
        AlbumFailure.Network -> R.string.album_failure_network
        AlbumFailure.Server -> R.string.album_failure_server
    }
