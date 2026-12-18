package app.fotobunker.optimise

import app.fotobunker.upload.ByteSource
import java.io.File
import java.io.IOException
import java.io.InputStream

/** A file an optimiser made, offered to the upload; reads again from any position. */
class FileByteSource(
    private val file: File,
) : ByteSource {
    override val length: Long = file.length()

    override fun open(offset: Long): InputStream =
        file.inputStream().also {
            if (it.skip(offset) != offset) {
                it.close()
                throw IOException("The file is shorter than its length")
            }
        }
}

/** Files are only ever made smaller: a result that is not smaller than the original is dropped. */
fun resultIsSmaller(
    resultBytes: Long,
    originalBytes: Long,
): Boolean = resultBytes < originalBytes
