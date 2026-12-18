package app.fotobunker.albums

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.session.AuthenticatedApi
import app.fotobunker.session.SessionStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AlbumsModule {
    @Provides
    @Singleton
    fun provideAlbumsRepository(
        @AuthenticatedApi factory: ApiClientFactory,
        store: SessionStore,
    ): AlbumsRepository = AlbumsRepository(factory, store)
}
