package app.fotobunker.upload

import app.fotobunker.optimise.OptimisedFiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class UploadAccountDataTest {
    @get:Rule val folder = TemporaryFolder()

    private val dao = FakeUploadDao()
    private val settings = FakeSettings(UploadSettings(autoBackup = true))
    private val guard = UploadItemGuard()
    private val queueLock = UploadQueueLock()
    private var cancelled = 0
    private var resumed = 0
    private var presetsForgotten = 0
    private val directory by lazy { folder.newFolder("optimise") }
    private val accountData by lazy {
        UploadAccountData(
            dao,
            settings,
            guard,
            queueLock,
            OptimisedFiles(directory),
            cancelWork = { cancelled++ },
            resumeWork = { resumed++ },
            forgetPresets = { presetsForgotten++ },
        )
    }

    private suspend fun queueOne() {
        dao.insert(
            UploadItem(
                sourceUri = "content://one",
                displayName = "one.jpg",
                kind = MediaKind.PHOTO,
                mime = "image/jpeg",
                originalBytes = 1,
                createdAtMillis = 1,
            ),
        )
    }

    @Test
    fun `a new account removes the optimised files of the old account`() =
        runTest {
            val leftover = File(directory, "photo-1.webp").apply { writeText("data") }
            queueOne()

            accountData.clearForNewAccount()

            assertFalse(leftover.exists())
        }

    @Test
    fun `a new account empties the queue and turns camera backup off`() =
        runTest {
            queueOne()
            settings.setBackupWatermark("images", 42)

            accountData.clearForNewAccount()

            assertEquals(emptyList<UploadItem>(), dao.items)
            assertFalse(settings.current().autoBackup)
            assertEquals(0L, settings.backupWatermark("images"))
            assertTrue(cancelled > 0)
            assertEquals(1, presetsForgotten)
        }

    @Test
    fun `resuming starts the work again and clears nothing`() =
        runTest {
            queueOne()

            accountData.resumeWork()

            assertEquals(1, resumed)
            assertEquals(1, dao.items.size)
            assertEquals(0, presetsForgotten)
        }

    @Test
    fun `stopping the work cancels it and leaves the queue`() =
        runTest {
            queueOne()

            accountData.stopWork()

            assertEquals(1, cancelled)
            assertEquals(1, dao.items.size)
        }

    @Test
    fun `clearing waits for the item that is being processed`() =
        runTest {
            queueOne()
            val release = CompletableDeferred<Unit>()
            val started = CompletableDeferred<Unit>()
            launch {
                guard.hold {
                    started.complete(Unit)
                    release.await()
                }
            }
            started.await()

            val cleared = async { accountData.clearForNewAccount() }
            yield()
            assertEquals(1, dao.items.size)

            release.complete(Unit)
            cleared.await()
            assertEquals(0, dao.items.size)
        }
}
