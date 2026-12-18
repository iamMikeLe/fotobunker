package app.fotobunker.library

import android.content.Context
import app.fotobunker.api.ApiClientFactory
import app.fotobunker.session.AuthenticatedApi
import app.fotobunker.session.SessionStore
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import javax.inject.Qualifier
import javax.inject.Singleton

/** The image loader that fetches thumbnails from the signed-in server. */
@Qualifier
annotation class ThumbnailImages

@Module
@InstallIn(SingletonComponent::class)
object LibraryModule {
    private const val DISK_CACHE_BYTES = 128L * 1024 * 1024
    private const val MEMORY_CACHE_PERCENT = 0.15

    @Provides
    @Singleton
    fun provideTimelineRepository(
        @AuthenticatedApi factory: ApiClientFactory,
        store: SessionStore,
    ): TimelineRepository = TimelineRepository(factory, store)

    /**
     * Thumbnails go through the authenticated client, so each request carries the token and a 401 refreshes it.
     * Coil's default HTTP cache rules apply: it follows the server's Cache-Control and ETag, so a cached thumbnail is
     * revalidated (304) instead of downloaded again. The disk cache lives in the app's cache folder, which the system may empty, and is capped at 128 MB.
     */
    @Provides
    @Singleton
    @ThumbnailImages
    fun provideThumbnailLoader(
        @ApplicationContext context: Context,
        @AuthenticatedApi client: OkHttpClient,
    ): ImageLoader =
        ImageLoader
            .Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { client.newBuilder().addInterceptor(ErrorCodeInterceptor()).build() }))
            }.diskCache {
                DiskCache
                    .Builder()
                    .directory(context.cacheDir.resolve("thumbnails").toOkioPath())
                    .maxSizeBytes(DISK_CACHE_BYTES)
                    .build()
            }.memoryCache { MemoryCache.Builder().maxSizePercent(context, MEMORY_CACHE_PERCENT).build() }
            .build()
}
