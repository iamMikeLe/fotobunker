package app.fotobunker.albums

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import app.fotobunker.library.TimelineRepository
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.UUID

const val ALBUM_ID = "44444444-4444-4444-8444-444444444444"
const val MEDIA_A = "11111111-1111-4111-8111-111111111111"
const val MEDIA_B = "22222222-2222-4222-8222-222222222222"
const val MEDIA_C = "33333333-3333-4333-8333-333333333333"

/** A repository for the view-model tests that talks to [server]. */
fun repositoryFor(server: MockWebServer): AlbumsRepository {
    val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
    return AlbumsRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
}

/** The timeline repository the album screen uses to move photos to the trash, talking to [server]. */
fun timelineRepositoryFor(server: MockWebServer): TimelineRepository {
    val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
    return TimelineRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
}

fun albumResponse(
    name: String = "Summer",
    count: Int = 0,
    code: Int = 200,
) = MockResponse().setResponseCode(code).setBody(
    """{"id":"$ALBUM_ID","name":"$name","coverMediaId":null,"mediaCount":$count,"createdAt":"2025-04-01T00:00:00Z"}""",
)

fun errorResponse(code: Int) = MockResponse().setResponseCode(code).setBody("""{"code":"error","message":"no"}""")

/** Waits for the network call a view model started on its scope; the answer arrives on another thread. */
fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T = runBlocking { withTimeout(5_000) { first(predicate) } }
