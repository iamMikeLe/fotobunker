package app.fotobunker.albums

import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumNameCheckTest {
    @Test
    fun `a name is trimmed and accepted`() {
        assertEquals(AlbumNameCheck.Valid("Summer"), checkAlbumName("  Summer  "))
    }

    @Test
    fun `a blank name is refused`() {
        assertEquals(AlbumNameCheck.Empty, checkAlbumName(""))
        assertEquals(AlbumNameCheck.Empty, checkAlbumName("  \t "))
    }

    @Test
    fun `a name of 100 characters is fine and 101 is too long`() {
        assertEquals(AlbumNameCheck.Valid("a".repeat(100)), checkAlbumName("a".repeat(100)))
        assertEquals(AlbumNameCheck.TooLong, checkAlbumName("a".repeat(101)))
    }
}
