package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Test

class OriginalUriResolverTest {
    private val camera = "content://media/external/images/media/42"
    private var granted = true
    private var openable = true

    private fun resolver() =
        OriginalUriResolver(
            holdsMediaLocation = { granted },
            originalOf = { "$it?requireOriginal=1" },
            canOpen = { openable },
        )

    @Test
    fun `a media store file is read through its original when locations may be read`() {
        assertEquals("$camera?requireOriginal=1", resolver().resolve(camera))
    }

    @Test
    fun `without the permission the plain address is used`() {
        granted = false
        assertEquals(camera, resolver().resolve(camera))
    }

    @Test
    fun `when the original cannot be opened the plain address is used`() {
        openable = false
        assertEquals(camera, resolver().resolve(camera))
    }

    @Test
    fun `a photo picker address is never asked for as an original`() {
        val picked = "content://media/picker/0/com.android.providers.media.photopicker/media/7"
        assertEquals(picked, resolver().resolve(picked))
    }

    @Test
    fun `a file is read as the original only when the permission is held and the original opens`() {
        assertEquals(true, resolver().readsOriginal(camera))
        granted = false
        assertEquals(false, resolver().readsOriginal(camera))
        granted = true
        openable = false
        assertEquals(false, resolver().readsOriginal(camera))
    }
}
