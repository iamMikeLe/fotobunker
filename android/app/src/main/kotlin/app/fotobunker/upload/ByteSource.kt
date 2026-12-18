package app.fotobunker.upload

import java.io.InputStream

/** A file that can be read again from any position, so a chunk can be resent without loading the file. */
interface ByteSource {
    val length: Long

    /** A new stream that starts [offset] bytes into the file. The caller closes it. */
    fun open(offset: Long): InputStream
}
