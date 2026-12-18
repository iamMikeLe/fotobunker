package app.fotobunker.optimise

import android.content.Context
import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.PresetsApi
import app.fotobunker.session.AuthenticatedApi
import app.fotobunker.session.SessionStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.SerializationException
import java.io.IOException
import javax.inject.Singleton
import app.fotobunker.api.generated.model.BitrateRange as ServerBitrateRange

/** Provides [CurrentPreset], which the photo optimiser and, later, the video optimiser read their settings from. */
@Module
@InstallIn(SingletonComponent::class)
object PresetModule {
    @Provides
    @Singleton
    fun providePresetStore(
        @ApplicationContext context: Context,
    ): PresetStore = DataStorePresetStore(context)

    @Provides
    @Singleton
    fun provideCurrentPreset(
        store: PresetStore,
        @AuthenticatedApi factory: ApiClientFactory,
        session: SessionStore,
    ): CurrentPreset = CurrentPreset(store, fetch = { fetchPresets(factory, session) })

    private suspend fun fetchPresets(
        factory: ApiClientFactory,
        session: SessionStore,
    ): List<OptimisePreset> {
        val serverUrl = session.current()?.serverUrl ?: throw IOException("Signed out")
        try {
            val reply = factory.create(serverUrl, PresetsApi::class.java).listPresets()
            val body = reply.body()
            if (!reply.isSuccessful || body == null) throw IOException("The server answered ${reply.code()}")
            return body.presets.map {
                OptimisePreset(
                    name = it.name.value,
                    photoLongSidePixels = it.photoLongSidePixels,
                    photoWebpQuality = it.photoWebpQuality,
                    hdrPhotoJpegQuality = it.hdrPhotoJpegQuality,
                    videoHeightPixels = it.videoHeightPixels,
                    videoBitrate30fps = it.videoBitrate30fps.toRange(),
                    videoBitrate60fps = it.videoBitrate60fps.toRange(),
                )
            }
        } catch (error: SerializationException) {
            throw IOException("The server answered with something unexpected", error)
        }
    }

    private fun ServerBitrateRange.toRange() = BitrateRange(minMegabitsPerSecond.toDouble(), maxMegabitsPerSecond.toDouble())
}
