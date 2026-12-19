package app.fotobunker.upload

import android.content.Context
import androidx.work.WorkManager
import app.fotobunker.api.ApiClientFactory
import app.fotobunker.optimise.CurrentPreset
import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.PhotoOptimiser
import app.fotobunker.optimise.VideoOptimiser
import app.fotobunker.session.AccountData
import app.fotobunker.session.AuthenticatedApi
import app.fotobunker.session.SessionStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object UploadModule {
    @Provides
    @Singleton
    fun provideMediaAccess(
        @ApplicationContext context: Context,
    ): MediaAccess = AndroidMediaAccess(context)

    @Provides
    @Singleton
    fun provideSettings(
        @ApplicationContext context: Context,
    ): UploadSettingsStore = DataStoreUploadSettings(context)

    @Provides
    @Singleton
    fun provideDeviceConditions(
        @ApplicationContext context: Context,
    ): DeviceConditions = AndroidDeviceConditions(context)

    @Provides
    @Singleton
    fun provideNotifications(
        @ApplicationContext context: Context,
    ): UploadNotifications = UploadNotifications(context)

    @Provides
    @Singleton
    fun provideQueue(
        dao: UploadDao,
        media: MediaAccess,
        sessions: SessionStore,
        queueLock: UploadQueueLock,
    ): UploadQueue = UploadQueue(dao, media, sessions, queueLock)

    @Provides
    @Singleton
    fun provideScheduler(
        @ApplicationContext context: Context,
        dao: UploadDao,
        settings: UploadSettingsStore,
    ): UploadScheduler = UploadScheduler(WorkManager.getInstance(context), dao, settings)

    @Provides
    @Singleton
    fun provideItemGuard(): UploadItemGuard = UploadItemGuard()

    @Provides
    @Singleton
    fun provideQueueLock(): UploadQueueLock = UploadQueueLock()

    @Provides
    @Singleton
    fun provideOptimisedFiles(
        @ApplicationContext context: Context,
    ): OptimisedFiles = OptimisedFiles(File(context.cacheDir, OptimisedFiles.FOLDER_NAME))

    @Provides
    fun provideOptimisedFileCleanup(
        dao: UploadDao,
        files: OptimisedFiles,
        guard: UploadItemGuard,
    ): OptimisedFileCleanup = OptimisedFileCleanup(dao, files, guard)

    @Provides
    @Singleton
    fun provideAccountData(
        dao: UploadDao,
        settings: UploadSettingsStore,
        guard: UploadItemGuard,
        queueLock: UploadQueueLock,
        files: OptimisedFiles,
        scheduler: UploadScheduler,
        currentPreset: CurrentPreset,
    ): AccountData =
        UploadAccountData(
            dao,
            settings,
            guard,
            queueLock,
            files,
            cancelWork = scheduler::cancelAll,
            resumeWork = scheduler::resume,
            forgetPresets = currentPreset::reset,
        )

    @Provides
    @Singleton
    fun provideCameraBackup(
        @ApplicationContext context: Context,
        queue: UploadQueue,
        settings: UploadSettingsStore,
    ): CameraBackup = CameraBackup(context, queue, settings)

    @Provides
    @Singleton
    fun provideMediaLookup(
        @AuthenticatedApi factory: ApiClientFactory,
        store: SessionStore,
    ): MediaLookup = ApiMediaLookup(factory, store)

    @Provides
    @Singleton
    fun provideSender(
        @AuthenticatedApi client: OkHttpClient,
        lookup: MediaLookup,
        store: SessionStore,
    ): UploadSender {
        val tusClient = client.newBuilder().writeTimeout(TUS_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
        return TusSender(TusUploader(TusClient(tusClient), lookup), store)
    }

    @Provides
    fun provideProcessor(
        dao: UploadDao,
        media: MediaAccess,
        lookup: MediaLookup,
        @PhotoOptimiser photoOptimiser: Optimiser,
        @VideoOptimiser videoOptimiser: Optimiser,
        files: OptimisedFiles,
        currentPreset: CurrentPreset,
        sender: UploadSender,
    ): UploadProcessor = UploadProcessor(dao, media, lookup, photoOptimiser, videoOptimiser, files, { currentPreset.get().name }, sender)

    private const val TUS_WRITE_TIMEOUT_SECONDS = 60L
}
