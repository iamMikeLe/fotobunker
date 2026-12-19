package app.fotobunker.optimise.photo

import android.content.Context
import app.fotobunker.optimise.CurrentPreset
import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.PhotoOptimiser
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File

/** Binds the photo optimiser; its output lives in the cache folder until the upload is done. */
@Module
@InstallIn(SingletonComponent::class)
object PhotoOptimiserModule {
    @Provides
    @PhotoOptimiser
    fun providePhotoOptimiser(
        @ApplicationContext context: Context,
        currentPreset: CurrentPreset,
    ): Optimiser = ImagePhotoOptimiser(File(context.cacheDir, OptimisedFiles.FOLDER_NAME), context.contentResolver) { currentPreset.get() }
}
