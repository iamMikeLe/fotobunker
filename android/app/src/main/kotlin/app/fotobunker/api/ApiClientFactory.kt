package app.fotobunker.api

import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Builds the generated Retrofit services for the server address the person signed in to. */
class ApiClientFactory(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
) {
    fun <T> create(
        baseUrl: String,
        service: Class<T>,
    ): T =
        Retrofit
            .Builder()
            .baseUrl(if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(service)
}
