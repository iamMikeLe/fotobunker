package app.fotobunker.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.fotobunker.R

/** The four destinations of the bottom bar. */
enum class TopLevelDestination(
    val route: Any,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
) {
    LIBRARY(Library, R.string.title_library, R.drawable.ic_library),
    UPLOAD(Upload, R.string.title_upload, R.drawable.ic_upload),
    ALBUMS(Albums, R.string.title_albums, R.drawable.ic_albums),
    SETTINGS(Settings, R.string.title_settings, R.drawable.ic_settings),
}
