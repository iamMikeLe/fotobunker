package app.fotobunker.settings

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.library.TimelineRepository
import app.fotobunker.session.AuthenticatedApi
import app.fotobunker.session.SessionStore
import app.fotobunker.upload.UploadScheduler
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SettingsModule {
    @Provides
    @Singleton
    fun provideSettingsServer(
        @AuthenticatedApi factory: ApiClientFactory,
        store: SessionStore,
        timeline: TimelineRepository,
    ): SettingsServer = ApiSettingsServer(factory, store, timeline)

    @Provides
    @Singleton
    fun provideUploadRescheduler(scheduler: UploadScheduler): UploadRescheduler = SchedulerUploadRescheduler(scheduler)
}
