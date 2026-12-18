package app.fotobunker.viewer

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient

/**
 * Where the video player reads bytes from. It goes through [client], the signed-in app's own client, so every request
 * carries the access token (and a 401 refreshes it); the player asks for byte ranges when the person seeks.
 */
@androidx.annotation.OptIn(UnstableApi::class) // OkHttpDataSource is Media3's unstable API
fun videoDataSourceFactory(client: OkHttpClient): DataSource.Factory = OkHttpDataSource.Factory(client)
