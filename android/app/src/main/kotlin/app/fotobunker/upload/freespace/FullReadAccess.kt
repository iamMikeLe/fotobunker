package app.fotobunker.upload.freespace

import android.Manifest
import android.os.Build

/**
 * Whether the app may read every file of the kind [uri] points to. Only then does an empty answer from the media
 * library mean the file is gone; with partial access (Android 14 "Select photos") or a revoked permission, rows
 * the app may not see are left out of the answer too.
 */
fun hasFullReadAccess(
    sdk: Int,
    uri: String,
    holds: (String) -> Boolean,
): Boolean {
    if (sdk < Build.VERSION_CODES.TIRAMISU) return holds(Manifest.permission.READ_EXTERNAL_STORAGE)
    val images = holds(Manifest.permission.READ_MEDIA_IMAGES)
    val videos = holds(Manifest.permission.READ_MEDIA_VIDEO)
    return when {
        "/images/" in uri -> images
        "/video/" in uri -> videos
        else -> images && videos
    }
}
