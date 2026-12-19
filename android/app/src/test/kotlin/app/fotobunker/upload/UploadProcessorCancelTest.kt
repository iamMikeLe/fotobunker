package app.fotobunker.upload

import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.PassThroughOptimiser
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream

class UploadProcessorCancelTest {
    private val dao = FakeUploadDao()
    private var reads = 0
    private lateinit var job: Job

    private val media =
        object : MediaAccess {
            override fun describe(uri: String) = error("not used")

            override fun open(uri: String) =
                object : ByteSource {
                    override val length = 100_000_000L

                    override fun open(offset: Long): InputStream =
                        object : InputStream() {
                            override fun read(): Int = 0

                            override fun read(
                                buffer: ByteArray,
                                offset: Int,
                                length: Int,
                            ): Int {
                                if (reads++ == 0) job.cancel()
                                return length
                            }
                        }
                }

            override fun inspect(
                uri: String,
                kind: MediaKind,
            ) = error("not used")
        }

    @Test
    fun `hashing a large file stops soon after the work is cancelled`() =
        runTest {
            val id =
                dao.insert(
                    UploadItem(
                        sourceUri = "content://a",
                        displayName = "a.mp4",
                        kind = MediaKind.VIDEO,
                        mime = "video/mp4",
                        originalBytes = 1,
                    ),
                )
            val processor =
                UploadProcessor(
                    dao,
                    media,
                    { null },
                    PassThroughOptimiser(),
                    PassThroughOptimiser(),
                    OptimisedFiles(File("build/unused-optimise")),
                    { "balanced" },
                ) { _, _, _, _ -> error("not used") }
            job = launch(start = CoroutineStart.LAZY) { processor.process(checkNotNull(dao.get(id))) }

            job.start()
            job.join()

            assertTrue(job.isCancelled)
            assertEquals(true, reads <= 2)
        }
}
