package app.fotobunker.upload

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** How much of the phone's photos and videos the app may read. */
enum class MediaAccessLevel { FULL, PARTIAL, NONE }

/** The runtime permissions auto-backup needs, which differ by Android version. The picker needs none. */
object MediaPermissions {
    /** What to ask for on [sdk]. On Android 14 and later the person may share only some photos. */
    fun required(sdk: Int): Array<String> =
        when {
            sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                arrayOf(
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                    Manifest.permission.ACCESS_MEDIA_LOCATION,
                )
            sdk >= Build.VERSION_CODES.TIRAMISU ->
                arrayOf(
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.ACCESS_MEDIA_LOCATION,
                )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)
        }

    /**
     * Whether a picked file can be traced to its original in the media library: all photos and videos readable, and
     * the location of photos allowed. Without both, the picker's copy (which has no location) is what is uploaded.
     */
    fun canReadOriginals(
        sdk: Int,
        granted: Set<String>,
    ): Boolean = levelFor(sdk, granted) == MediaAccessLevel.FULL && Manifest.permission.ACCESS_MEDIA_LOCATION in granted

    fun levelFor(
        sdk: Int,
        granted: Set<String>,
    ): MediaAccessLevel {
        val full =
            if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_IMAGES in granted && Manifest.permission.READ_MEDIA_VIDEO in granted
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE in granted
            }
        return when {
            full -> MediaAccessLevel.FULL
            sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED in granted -> MediaAccessLevel.PARTIAL
            else -> MediaAccessLevel.NONE
        }
    }
}

/** The media permissions from [MediaPermissions.required] that the person has granted. */
internal fun grantedMediaPermissions(context: Context): Set<String> =
    MediaPermissions
        .required(Build.VERSION.SDK_INT)
        .filter { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        .toSet()
