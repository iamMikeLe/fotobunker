package app.fotobunker.optimise.photo

import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.PassThroughOptimiser
import app.fotobunker.optimise.PhotoOptimiser
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Binds the photo optimiser. Pass-through until the photo optimiser replaces it; only this file changes then. */
@Module
@InstallIn(SingletonComponent::class)
object PhotoOptimiserModule {
    @Provides
    @PhotoOptimiser
    fun providePhotoOptimiser(): Optimiser = PassThroughOptimiser()
}
