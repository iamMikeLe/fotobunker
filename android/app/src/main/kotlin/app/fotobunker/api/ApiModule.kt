package app.fotobunker.api

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ApiModule {
    @Provides
    @Singleton
    fun provideJson(): Json =
        Json {
            ignoreUnknownKeys = true
            serializersModule = contextualSerializersModule
        }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient =
        // The plain client carries passwords and refresh tokens in request bodies: a redirect is an answer
        // to report, never somewhere to send them on.
        OkHttpClient
            .Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    @Provides
    @Singleton
    fun provideApiClientFactory(
        okHttpClient: OkHttpClient,
        json: Json,
    ): ApiClientFactory = ApiClientFactory(okHttpClient, json)
}
