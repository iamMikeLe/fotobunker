package app.fotobunker.upload

import java.time.Instant

/** The tus `Upload-Metadata` the server requires and accepts (snake_case keys, see `openapi/api.yaml`). */
fun uploadMetadata(
    item: UploadItem,
    /** The name of the preset the file was optimised with, when it was. */
    preset: String? = null,
): Map<String, String> {
    val takenAt = checkNotNull(item.takenAtMillis) { "The time the file was taken is read before it is uploaded" }
    return buildMap {
        val uploadSha256 = checkNotNull(item.uploadSha256)
        put("sha256", uploadSha256)
        // A smaller copy says which file it was made from, so the server still finds the duplicate.
        item.sha256?.takeIf { it != uploadSha256 }?.let { put("original_sha256", it) }
        put("taken_at", Instant.ofEpochMilli(takenAt).toString())
        item.timezone?.let { put("timezone", it) }
        put("kind", item.kind.name.lowercase())
        put("mime", item.mime)
        put("width", checkNotNull(item.width).toString())
        put("height", checkNotNull(item.height).toString())
        put("original_bytes", item.originalBytes.toString())
        item.durationMillis?.let { put("duration_ms", it.toString()) }
        if (item.hdr) put("hdr", "true")
        preset?.let { put("preset", it) }
        val latitude = item.latitude
        val longitude = item.longitude
        if (latitude != null && longitude != null) {
            put("latitude", latitude.toString())
            put("longitude", longitude.toString())
        }
    }
}
