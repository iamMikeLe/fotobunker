package app.fotobunker.upload

import android.Manifest
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaPermissionsOriginalsTest {
    private val sdk = Build.VERSION_CODES.TIRAMISU
    private val images = Manifest.permission.READ_MEDIA_IMAGES
    private val video = Manifest.permission.READ_MEDIA_VIDEO
    private val location = Manifest.permission.ACCESS_MEDIA_LOCATION

    @Test
    fun `originals can be read with full media access and location access`() {
        assertEquals(true, MediaPermissions.canReadOriginals(sdk, setOf(images, video, location)))
    }

    @Test
    fun `originals cannot be read without location access or with only some photos shared`() {
        assertEquals(false, MediaPermissions.canReadOriginals(sdk, setOf(images, video)))
        assertEquals(false, MediaPermissions.canReadOriginals(sdk, setOf(images, location)))
        val partial = setOf(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, location)
        assertEquals(false, MediaPermissions.canReadOriginals(Build.VERSION_CODES.UPSIDE_DOWN_CAKE, partial))
    }
}
