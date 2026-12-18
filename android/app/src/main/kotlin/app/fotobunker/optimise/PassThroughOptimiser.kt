package app.fotobunker.optimise

/** Uploads the file unchanged: the stand-in until the photo and video optimisers exist. */
class PassThroughOptimiser : Optimiser {
    override suspend fun optimise(
        input: OptimiserInput,
        onProgress: (Float) -> Unit,
    ): OptimiserOutput {
        onProgress(1f)
        return OptimiserOutput(input.source, input.mime, isOriginal = true)
    }
}
