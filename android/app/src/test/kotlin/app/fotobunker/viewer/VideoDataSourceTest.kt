package app.fotobunker.viewer

import android.net.Uri
import androidx.media3.datasource.DataSpec
import app.fotobunker.api.generated.model.Role
import app.fotobunker.session.BearerInterceptor
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VideoDataSourceTest {
    private val server = MockWebServer()
    private val id = "11111111-1111-4111-8111-111111111111"

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    private fun dataSource(): androidx.media3.datasource.DataSource {
        val session = Session(server.url("/").toString(), "access-token", "refresh", UUID.randomUUID(), Role.USER)
        val client = OkHttpClient.Builder().addInterceptor(BearerInterceptor(InMemorySessionStore(session))).build()
        return videoDataSourceFactory(client).createDataSource()
    }

    @Test
    fun `the player asks for the file with the access token`() {
        server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(100))).setHeader("Content-Type", "video/mp4"))
        val source = dataSource()
        source.open(DataSpec(Uri.parse(server.url("/api/v1/media/$id/file").toString())))
        val request = server.takeRequest()
        source.close()
        assertEquals("/api/v1/media/$id/file", request.path)
        assertEquals("Bearer access-token", request.getHeader("Authorization"))
        assertNull(request.getHeader("Range"))
    }

    @Test
    fun `seeking asks for a byte range, with the access token`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 1000-1099/5000")
                .setBody(Buffer().write(ByteArray(100))),
        )
        val source = dataSource()
        source.open(DataSpec(Uri.parse(server.url("/api/v1/media/$id/file").toString()), 1_000L, 100L))
        val request = server.takeRequest()
        source.close()
        assertEquals("bytes=1000-1099", request.getHeader("Range"))
        assertEquals("Bearer access-token", request.getHeader("Authorization"))
    }
}
