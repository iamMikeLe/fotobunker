import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppVersionTest {
    @Test
    fun `a release tag gives its name and a code ordered by version`() {
        val version = AppVersion.fromTag("v1.2.3")
        assertEquals("1.2.3", version?.name)
        assertEquals(1_02_03_99, version?.code)
    }

    @Test
    fun `a pre-release tag sorts before the release it leads up to`() {
        val release = AppVersion.fromTag("v1.2.3")
        val candidate = AppVersion.fromTag("v1.2.3-rc.1")
        assertEquals("1.2.3-rc.1", candidate?.name)
        assertEquals(true, candidate!!.code < release!!.code)
    }

    @Test
    fun `git describe output with commits after the tag is a development build`() {
        val version = AppVersion.fromTag("v1.2.3-4-gabc1234")
        assertEquals("1.2.3-4-gabc1234", version?.name)
        assertEquals(1_02_03_00, version?.code)
    }

    @Test
    fun `anything that is not a version gives nothing`() {
        assertNull(AppVersion.fromTag(""))
        assertNull(AppVersion.fromTag("latest"))
        assertNull(AppVersion.fromTag("v1.2"))
    }
}
