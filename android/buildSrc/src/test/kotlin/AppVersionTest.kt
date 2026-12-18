import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {
    private fun code(tag: String): Int = checkNotNull(AppVersion.fromTag(tag)) { "no version for $tag" }.code

    @Test
    fun `a release tag gives its name and a code ending in 99`() {
        val version = checkNotNull(AppVersion.fromTag("v1.2.3"))
        assertEquals("1.2.3", version.name)
        assertEquals(1_02_03_99, version.code)
    }

    @Test
    fun `a pre-release number is the last two digits`() {
        assertEquals(1_02_03_01, code("v1.2.3-rc.1"))
        assertEquals(1_02_03_07, code("v1.2.3-beta.7"))
        assertEquals("1.2.3-rc.1", AppVersion.fromTag("v1.2.3-rc.1")?.name)
    }

    @Test
    fun `a build after a release tag takes the next patch slot, after a pre-release it keeps that code`() {
        val build = checkNotNull(AppVersion.fromTag("v1.2.3-5-gabc1234"))
        assertEquals("1.2.3-5-gabc1234", build.name)
        assertEquals(1_02_04_00, build.code)
        assertEquals(code("v1.2.3-rc.2"), code("v1.2.3-rc.2-4-gabc1234"))
    }

    @Test
    fun `codes are ordered like the versions`() {
        val tags = listOf("v1.2.3-rc.1", "v1.2.3-rc.2", "v1.2.3", "v1.2.3-5-gabc1234", "v1.2.4-rc.1", "v1.3.0")
        val codes = tags.map(::code)
        assertEquals(codes.sorted(), codes)
        assertEquals(codes.size, codes.toSet().size)
    }

    @Test
    fun `anything that is not a supported version gives nothing`() {
        listOf("", "latest", "v1.2", "v1.2.3-alpha", "v1.2.3-rc.0", "v1.2.3-rc.99", "v1.100.0", "v1.0.100", "v1.0.99-2-gabc1234")
            .forEach { assertNull(it, AppVersion.fromTag(it)) }
        assertTrue(AppVersion.fromTag("v1.0.99") != null)
    }
}
