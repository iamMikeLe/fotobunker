package app.fotobunker.session

import app.fotobunker.api.generated.model.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class AccountTest {
    private val user = UUID.randomUUID()

    private fun account(
        serverUrl: String,
        userId: UUID = user,
    ) = Session(serverUrl, "a", "r", userId, Role.USER).account

    @Test
    fun `letter case, a trailing slash and the default port do not make another server`() {
        val base = account("https://photos.example.com")

        assertEquals(base, account("HTTPS://Photos.Example.COM/"))
        assertEquals(base, account("https://photos.example.com:443"))
    }

    @Test
    fun `another scheme, host, port or user is another account`() {
        val base = account("https://photos.example.com")

        assertNotEquals(base, account("http://photos.example.com"))
        assertNotEquals(base, account("https://other.example.com"))
        assertNotEquals(base, account("https://photos.example.com:8443"))
        assertNotEquals(base, account("https://photos.example.com", UUID.randomUUID()))
    }

    @Test
    fun `a call's origin matches only the same scheme, host, port and user`() {
        val base = account("https://photos.example.com")

        assertTrue(base.sharesOriginAndUserWith(account("https://photos.example.com/")))
        assertFalse(base.sharesOriginAndUserWith(account("http://photos.example.com")))
        assertFalse(base.sharesOriginAndUserWith(account("https://photos.example.com:8443")))
        assertFalse(base.sharesOriginAndUserWith(account("https://other.example.com")))
        assertFalse(base.sharesOriginAndUserWith(account("https://photos.example.com", UUID.randomUUID())))
    }
}
