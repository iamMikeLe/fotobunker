package app.fotobunker.signin

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerAddressTest {
    private fun parse(
        input: String,
        allowLocalHttp: Boolean = false,
    ) = parseServerAddress(input, allowLocalHttp)

    @Test
    fun `adds https when the scheme is missing`() {
        assertEquals(ServerAddressResult.Valid("https://media.example.com"), parse("media.example.com"))
    }

    @Test
    fun `trims spaces and trailing slashes`() {
        assertEquals(ServerAddressResult.Valid("https://example.com"), parse("  https://example.com/// "))
        assertEquals(ServerAddressResult.Valid("https://example.com/photos"), parse("https://example.com/photos/"))
    }

    @Test
    fun `keeps the port`() {
        assertEquals(ServerAddressResult.Valid("https://example.com:8443"), parse("example.com:8443"))
    }

    @Test
    fun `rejects http for other hosts`() {
        val insecure = ServerAddressResult.Invalid(ServerAddressError.INSECURE_HTTP)
        assertEquals(insecure, parse("http://example.com"))
        assertEquals(insecure, parse("HTTP://example.com", allowLocalHttp = true))
        assertEquals(insecure, parse("http://localhost.example.com", allowLocalHttp = true))
        assertEquals(insecure, parse("http://192.168.1.20:3000", allowLocalHttp = true))
    }

    @Test
    fun `allows http for localhost and the emulator host only when local http is allowed`() {
        assertEquals(ServerAddressResult.Valid("http://localhost:3000"), parse("http://localhost:3000", allowLocalHttp = true))
        assertEquals(ServerAddressResult.Valid("http://10.0.2.2:3000"), parse("http://10.0.2.2:3000/", allowLocalHttp = true))
        assertEquals(ServerAddressResult.Invalid(ServerAddressError.INSECURE_HTTP), parse("http://localhost:3000"))
    }

    @Test
    fun `rejects empty and malformed addresses`() {
        assertEquals(ServerAddressResult.Invalid(ServerAddressError.EMPTY), parse("   "))
        assertEquals(ServerAddressResult.Invalid(ServerAddressError.MALFORMED), parse("ftp://example.com"))
        assertEquals(ServerAddressResult.Invalid(ServerAddressError.MALFORMED), parse("https://"))
        assertEquals(ServerAddressResult.Invalid(ServerAddressError.MALFORMED), parse("https://example.com/?a=b"))
    }
}
