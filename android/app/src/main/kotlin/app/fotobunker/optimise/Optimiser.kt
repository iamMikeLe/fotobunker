package app.fotobunker.optimise

import app.fotobunker.upload.ByteSource
import javax.inject.Qualifier

/** What an optimiser starts from. */
data class OptimiserInput(
    val source: ByteSource,
    val mime: String,
)

/**
 * What an optimiser hands back. When [isOriginal] is true, [source] is the input and nothing needs
 * cleaning up; otherwise it is a file the optimiser made, and [cleanup] removes it after the upload.
 * [width] and [height] are the new size in pixels, [hdr] whether the result is HDR and [preset] the name of the
 * preset it used; each is null when the optimiser changed nothing about it.
 */
data class OptimiserOutput(
    val source: ByteSource,
    val mime: String,
    val isOriginal: Boolean,
    val width: Int? = null,
    val height: Int? = null,
    val hdr: Boolean? = null,
    val preset: String? = null,
    val cleanup: () -> Unit = {},
)

/** Makes a photo or video smaller before upload. The result must never be larger than the input. */
interface Optimiser {
    /** Reports progress from 0 to 1 through [onProgress]. */
    suspend fun optimise(
        input: OptimiserInput,
        onProgress: (Float) -> Unit,
    ): OptimiserOutput
}

@Qualifier
annotation class PhotoOptimiser

@Qualifier
annotation class VideoOptimiser
