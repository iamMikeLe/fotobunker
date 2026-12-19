package app.fotobunker.optimise

/** Uploads the file unchanged, for tests that do not care about optimising. */
class PassThroughOptimiser : Optimiser {
    override suspend fun optimise(
        input: OptimiserInput,
        onProgress: (Float) -> Unit,
    ): OptimiserOutput {
        onProgress(1f)
        return OptimiserOutput(input.source, input.mime, isOriginal = true)
    }
}
