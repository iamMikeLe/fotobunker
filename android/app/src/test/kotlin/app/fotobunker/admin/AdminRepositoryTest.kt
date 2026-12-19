package app.fotobunker.admin

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.UUID

class AdminRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: AdminRepository
    private val userId = "11111111-1111-4111-8111-111111111111"

    @Before
    fun start() {
        server.start()
        val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.ADMIN)
        repository = AdminRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun userJson(
        quota: String = "null",
        disabledAt: String = "null",
        removedAt: String = "null",
        deletesAt: String = "null",
    ) =
        """{"id":"$userId","username":"sam","role":"user","quotaBytes":$quota,"createdAt":"2025-04-01T00:00:00Z","disabledAt":$disabledAt,"removedAt":$removedAt,"deletesAt":$deletesAt}"""

    @Test
    fun `lists the users with their state`() =
        runTest {
            server.enqueue(
                MockResponse().setBody("""{"users":[${userJson("1000")},${userJson(disabledAt = "\"2025-05-01T00:00:00Z\"")}]}"""),
            )

            val users = repository.users()

            assertEquals(listOf("sam", "sam"), users.map { it.username })
            assertEquals(1000L, users[0].quotaBytes)
            assertFalse(users[0].isDisabled)
            assertTrue(users[1].isDisabled)
            assertEquals("/api/v1/admin/users", server.takeRequest().path)
        }

    @Test
    fun `reads when a removed user is deleted for good`() =
        runTest {
            val removed = userJson(removedAt = "\"2025-05-01T00:00:00Z\"", deletesAt = "\"2025-05-31T00:00:00Z\"")
            server.enqueue(MockResponse().setBody("""{"users":[${userJson()},$removed]}"""))

            val users = repository.users()

            assertFalse(users[0].isRemoved)
            assertTrue(users[1].isRemoved)
            assertEquals(Instant.parse("2025-05-31T00:00:00Z"), users[1].deletesAt)
        }

    @Test
    fun `removes and restores a user`() =
        runTest {
            val removed = userJson(removedAt = "\"2025-05-01T00:00:00Z\"", deletesAt = "\"2025-05-31T00:00:00Z\"")
            server.enqueue(MockResponse().setBody(removed))
            server.enqueue(MockResponse().setBody(userJson()))

            assertTrue(repository.removeUser(UUID.fromString(userId)).isRemoved)
            assertFalse(repository.restoreUser(UUID.fromString(userId)).isRemoved)

            val first = server.takeRequest()
            assertEquals("DELETE", first.method)
            assertEquals("/api/v1/admin/users/$userId", first.path)
            val second = server.takeRequest()
            assertEquals("POST", second.method)
            assertEquals("/api/v1/admin/users/$userId/restore", second.path)
        }

    @Test
    fun `a refused removal names the conflict`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(409).setBody("""{"code":"conflict","message":"last admin"}"""))

            try {
                repository.removeUser(UUID.fromString(userId))
                fail("expected a refusal")
            } catch (error: AdminRequestException) {
                assertEquals(AdminProblem.CONFLICT, error.problem)
            }
        }

    @Test
    fun `counts the days left in the bin, a part of a day as a whole one`() {
        val deletesAt = Instant.parse("2025-05-31T12:00:00Z")

        assertEquals(30, daysLeftInBin(deletesAt, Instant.parse("2025-05-01T12:00:00Z")))
        assertEquals(1, daysLeftInBin(deletesAt, Instant.parse("2025-05-31T00:00:00Z")))
        assertEquals(0, daysLeftInBin(deletesAt, Instant.parse("2025-06-02T00:00:00Z")))
    }

    @Test
    fun `creates a user from a username, a password and a quota`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(201).setBody(userJson("5000")))

            val created = repository.createUser("sam", "a-long-enough-password", 5000L)

            assertEquals("sam", created.username)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/admin/users", request.path)
            val body = request.body.readUtf8()
            assertTrue(body.contains("\"username\":\"sam\""))
            assertTrue(body.contains("\"password\":\"a-long-enough-password\""))
            assertTrue(body.contains("\"quotaBytes\":5000"))
        }

    @Test
    fun `a 403 is an error that says the person is not an admin`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"code":"forbidden","message":"Admins only"}"""))

            try {
                repository.createUser("sam", "a-long-enough-password", null)
                fail("expected an error")
            } catch (error: AdminRequestException) {
                assertEquals(403, error.statusCode)
                assertEquals(AdminProblem.ADMINS_ONLY, error.problem)
            }
        }

    @Test
    fun `a taken username is a conflict`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(409).setBody("""{"code":"conflict","message":"taken"}"""))

            try {
                repository.createUser("sam", "a-long-enough-password", null)
                fail("expected an error")
            } catch (error: AdminRequestException) {
                assertEquals(AdminProblem.CONFLICT, error.problem)
            }
        }

    @Test
    fun `disables a user and resets a password with one patch each`() =
        runTest {
            server.enqueue(MockResponse().setBody(userJson(disabledAt = "\"2025-05-01T00:00:00Z\"")))
            server.enqueue(MockResponse().setBody(userJson()))

            val disabled = repository.setDisabled(UUID.fromString(userId), true)
            repository.resetPassword(UUID.fromString(userId), "another-long-password")

            assertTrue(disabled.isDisabled)
            val first = server.takeRequest()
            assertEquals("PATCH", first.method)
            assertEquals("/api/v1/admin/users/$userId", first.path)
            assertEquals("""{"disabled":true}""", first.body.readUtf8())
            assertEquals("""{"password":"another-long-password"}""", server.takeRequest().body.readUtf8())
        }

    @Test
    fun `removing a quota sends an explicit null`() =
        runTest {
            server.enqueue(MockResponse().setBody(userJson()))
            server.enqueue(MockResponse().setBody(userJson("2048")))

            val unlimited = repository.setQuota(UUID.fromString(userId), null)
            val limited = repository.setQuota(UUID.fromString(userId), 2048L)

            assertNull(unlimited.quotaBytes)
            assertEquals(2048L, limited.quotaBytes)
            assertEquals("""{"quotaBytes":null}""", server.takeRequest().body.readUtf8())
            assertEquals("""{"quotaBytes":2048}""", server.takeRequest().body.readUtf8())
        }

    @Test
    fun `reads the server storage and changes the default preset`() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"totalUsedBytes":300,"freeBytes":700,"users":[{"userId":"$userId","username":"sam","usedBytes":300,"savedBytes":0,"quotaBytes":null}]}""",
                ),
            )
            server.enqueue(MockResponse().setBody("""{"defaultPreset":"high_quality"}"""))

            val storage = repository.storage()
            val preset = repository.setDefaultPreset("high_quality")

            assertEquals(300L, storage.usedBytes)
            assertEquals(1000L, storage.totalBytes)
            assertEquals(300L, storage.usedByUser[UUID.fromString(userId)])
            assertEquals("high_quality", preset)
            assertEquals("/api/v1/admin/storage", server.takeRequest().path)
            assertEquals("""{"defaultPreset":"high_quality"}""", server.takeRequest().body.readUtf8())
        }
}
