package app.fotobunker.upload.freespace

import android.Manifest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullReadAccessTest {
    private val image = "content://media/external/images/media/1"
    private val video = "content://media/external_primary/video/media/2"
    private val tiramisu = 33
    private val upsideDownCake = 34

    private fun holding(vararg granted: String): (String) -> Boolean = { it in granted }

    @Test
    fun onAndroid13AndLaterTheMatchingMediaPermissionIsNeeded() {
        assertTrue(hasFullReadAccess(tiramisu, image, holding(Manifest.permission.READ_MEDIA_IMAGES)))
        assertFalse(hasFullReadAccess(tiramisu, image, holding(Manifest.permission.READ_MEDIA_VIDEO)))
        assertTrue(hasFullReadAccess(tiramisu, video, holding(Manifest.permission.READ_MEDIA_VIDEO)))
    }

    @Test
    fun partialAccessIsNotFullAccess() {
        assertFalse(hasFullReadAccess(upsideDownCake, image, holding(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)))
    }

    @Test
    fun beforeAndroid13ReadingStorageIsEnough() {
        assertTrue(hasFullReadAccess(30, image, holding(Manifest.permission.READ_EXTERNAL_STORAGE)))
        assertFalse(hasFullReadAccess(30, video, holding()))
    }

    @Test
    fun anUnknownKindNeedsBothPermissions() {
        val other = "content://media/external/file/5"
        assertFalse(hasFullReadAccess(tiramisu, other, holding(Manifest.permission.READ_MEDIA_IMAGES)))
        assertTrue(hasFullReadAccess(tiramisu, other, holding(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)))
    }
}
