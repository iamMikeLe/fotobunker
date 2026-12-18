package app.fotobunker.albums

import app.fotobunker.library.LibraryRequestException
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class AlbumFailureTest {
    @Test
    fun `a 404 means the album or an item is gone`() {
        assertEquals(AlbumFailure.NotFound, albumFailure(LibraryRequestException(404)))
    }

    @Test
    fun `a 400 means the name was refused`() {
        assertEquals(AlbumFailure.Invalid, albumFailure(LibraryRequestException(400)))
    }

    @Test
    fun `an unreachable server is a network failure and anything else a server failure`() {
        assertEquals(AlbumFailure.Network, albumFailure(IOException("offline")))
        assertEquals(AlbumFailure.Server, albumFailure(LibraryRequestException(500)))
        assertEquals(AlbumFailure.Server, albumFailure(SerializationException("bad body")))
    }
}
