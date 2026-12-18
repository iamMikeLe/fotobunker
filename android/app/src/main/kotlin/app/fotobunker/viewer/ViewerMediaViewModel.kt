package app.fotobunker.viewer

import androidx.lifecycle.ViewModel
import androidx.media3.datasource.DataSource
import app.fotobunker.library.ThumbnailImages
import app.fotobunker.session.AuthenticatedApi
import coil3.ImageLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import okhttp3.OkHttpClient
import javax.inject.Inject

/** Hands the screen what it loads pictures and videos with; both go through the signed-in client. */
@HiltViewModel
class ViewerMediaViewModel
    @Inject
    constructor(
        @ThumbnailImages val imageLoader: ImageLoader,
        @AuthenticatedApi client: OkHttpClient,
    ) : ViewModel() {
        val dataSourceFactory: DataSource.Factory = videoDataSourceFactory(client)
    }
