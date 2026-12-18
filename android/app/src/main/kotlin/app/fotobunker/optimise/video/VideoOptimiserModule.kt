package app.fotobunker.optimise.video

import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.PassThroughOptimiser
import app.fotobunker.optimise.VideoOptimiser
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Binds the video optimiser. Pass-through until the video optimiser replaces it; only this file changes then. */
@Module
@InstallIn(SingletonComponent::class)
object VideoOptimiserModule {
    @Provides
    @VideoOptimiser
    fun provideVideoOptimiser(): Optimiser = PassThroughOptimiser()
}
