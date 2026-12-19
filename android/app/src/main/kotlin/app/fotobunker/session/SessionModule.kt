package app.fotobunker.session

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import app.fotobunker.BuildConfig
import app.fotobunker.api.ApiClientFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import javax.inject.Qualifier
import javax.inject.Singleton

/** An [ApiClientFactory] whose calls carry the access token and are refreshed once on 401. */
@Qualifier
annotation class AuthenticatedApi

/** An [ApiClientFactory] whose calls carry the access token but are never refreshed (sign-out). */
@Qualifier
annotation class BearerOnlyApi

@Module
@InstallIn(SingletonComponent::class)
object SessionModule {
    @Provides
    @Singleton
    fun provideSessionStore(
        @ApplicationContext context: Context,
    ): SessionStore =
        DataStoreSessionStore(
            PreferenceDataStoreFactory.create(produceFile = { context.preferencesDataStoreFile("session") }),
            KeystoreSessionCipher(),
        )

    @Provides
    @Singleton
    fun provideSessionRefresher(
        client: OkHttpClient,
        json: Json,
        store: SessionStore,
    ): SessionRefresher = SessionRefresher(store, client, json)

    @Provides
    @Singleton
    @BearerOnlyApi
    fun provideBearerOnlyFactory(
        client: OkHttpClient,
        json: Json,
        store: SessionStore,
    ): ApiClientFactory = ApiClientFactory(client.newBuilder().addInterceptor(BearerInterceptor(store)).build(), json)

    /** The bearer client with the refresh-on-401 authenticator; calls that are not Retrofit services (tus) use it directly. */
    @Provides
    @Singleton
    @AuthenticatedApi
    fun provideAuthenticatedClient(
        client: OkHttpClient,
        store: SessionStore,
        refresher: SessionRefresher,
    ): OkHttpClient =
        client
            .newBuilder()
            // Unlike the plain client it follows redirects (media, thumbnails); OkHttp drops the Authorization header on another host.
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(BearerInterceptor(store))
            .authenticator(TokenAuthenticator(refresher))
            .build()

    @Provides
    @Singleton
    @AuthenticatedApi
    fun provideAuthenticatedFactory(
        @AuthenticatedApi client: OkHttpClient,
        json: Json,
    ): ApiClientFactory = ApiClientFactory(client, json)

    @Provides
    @Singleton
    fun provideSessionLossWatcher(
        store: SessionStore,
        accountData: AccountData,
    ): SessionLossWatcher = SessionLossWatcher(store, accountData, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    @Provides
    @Singleton
    fun provideSessionRepository(
        store: SessionStore,
        plainFactory: ApiClientFactory,
        @BearerOnlyApi bearerFactory: ApiClientFactory,
        refresher: SessionRefresher,
        accountData: AccountData,
        @ApplicationContext context: Context,
    ): SessionRepository =
        ServerSessionRepository(
            store = store,
            plainFactory = plainFactory,
            bearerFactory = bearerFactory,
            refresher = refresher,
            allowLocalHttp = BuildConfig.DEBUG,
            deviceName = Build.MODEL,
            lastAccount =
                DataStoreLastAccountStore(
                    PreferenceDataStoreFactory.create(produceFile = {
                        context.preferencesDataStoreFile("last_account")
                    }),
                ),
            accountData = accountData,
        )
}
