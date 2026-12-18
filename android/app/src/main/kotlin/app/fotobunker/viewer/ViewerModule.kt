package app.fotobunker.viewer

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
object ViewerModule {
    @Provides
    @Singleton
    fun provideViewerGateway(
        @AuthenticatedApi factory: ApiClientFactory,
        store: SessionStore,
    ): ViewerGateway = ViewerRepository(factory, store)
}
