package app.fotobunker.optimise.video

import android.content.Context
import app.fotobunker.optimise.CurrentPreset
import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.VideoOptimiser
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File

/** Binds the video optimiser; its output lives in the cache folder until the upload is done. */
@Module
@InstallIn(SingletonComponent::class)
object VideoOptimiserModule {
    @Provides
    @VideoOptimiser
    fun provideVideoOptimiser(
        @ApplicationContext context: Context,
        currentPreset: CurrentPreset,
    ): Optimiser = Media3VideoOptimiser(context, File(context.cacheDir, OptimisedFiles.FOLDER_NAME)) { currentPreset.get() }
}
