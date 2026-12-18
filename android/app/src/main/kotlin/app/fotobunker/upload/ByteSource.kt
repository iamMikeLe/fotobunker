package app.fotobunker.upload

import java.io.InputStream

/** A file that can be read again from any position, so a chunk can be resent without loading the file. */
interface ByteSource {
    val length: Long

    /**
     * Where the same bytes can be read from as a content URI, so an optimiser can decode straight from it instead of
     * copying the file first; null for a file that exists only as this stream.
     */
    val contentUri: String? get() = null

    /** A new stream that starts [offset] bytes into the file. The caller closes it. */
    fun open(offset: Long): InputStream
}
