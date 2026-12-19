package app.fotobunker.upload

import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.PassThroughOptimiser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import kotlin.random.Random

/**
 * Many items with random behaviour, outages of the lookup and random drops, run after run with the real processor and
 * loop: healthy and flaky-but-advancing items always end uploaded, items that always fail always end failed, and the
 * queue always ends.
 */
class UploadQueueSimulationTest {
    private enum class Kind { HEALTHY, ALWAYS_FAILS, FLAKY }

    private class Plan(
        val kind: Kind,
        val failure: () -> UploadUnavailable,
        val dropsBeforeSuccess: Int,
    )

    private val media =
        object : MediaAccess {
            private val bytes = "abc".toByteArray()

            override fun describe(uri: String) = error("not used")

            override fun open(uri: String) =
                object : ByteSource {
                    override val length = bytes.size.toLong()

                    override fun open(offset: Long): InputStream = ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
                }

            override fun inspect(
                uri: String,
                kind: MediaKind,
            ) = MediaDetails(takenAt = Instant.parse("2026-12-12T14:10:00Z"), timezone = "Europe/Zurich", width = 4000, height = 3000)
        }

    private fun answered(status: Int) = { UploadUnavailable("The server answered $status", null, status) }

    private val failures =
        listOf(
            answered(401),
            answered(429),
            answered(500),
            answered(503),
            answered(504),
            { UploadUnavailable("The server could not be reached", IOException("reset")) },
        )

    private suspend fun simulate(seed: Int) {
        val random = Random(seed)
        val dao = FakeUploadDao()
        val plans = HashMap<String, Plan>()
        repeat(ITEMS) { index ->
            val name = "item-$index"
            val kind =
                when (random.nextInt(100)) {
                    in 0..59 -> Kind.HEALTHY
                    in 60..84 -> Kind.ALWAYS_FAILS
                    else -> Kind.FLAKY
                }
            plans[name] = Plan(kind, failures.random(random), random.nextInt(1, 6))
            dao.insert(
                UploadItem(
                    sourceUri = "content://$name",
                    displayName = name,
                    kind = MediaKind.PHOTO,
                    mime = "image/jpeg",
                    originalBytes = 3,
                ),
            )
        }
        // The lookup is down for a few windows of runs, each with another kind of answer.
        val outages = List(4) { random.nextInt(0, 60).let { start -> start..(start + random.nextInt(1, 15)) } }
        var runNumber = 0
        val dropsSoFar = HashMap<String, Int>()
        var randomDrops = 0
        val processor =
            UploadProcessor(
                queue = dao,
                media = media,
                lookup = {
                    if (outages.any { runNumber in it }) {
                        when (runNumber % 3) {
                            0 -> throw UploadUnavailable("The server answered 503", null, 503)
                            1 -> throw UploadRefused(404, FailureReason.REJECTED, "no route")
                            else -> throw UploadUnavailable("The server could not be reached", IOException("offline"))
                        }
                    }
                    null
                },
                photoOptimiser = PassThroughOptimiser(),
                videoOptimiser = PassThroughOptimiser(),
                files = OptimisedFiles(File("build/simulation-unused")),
                presetName = { "balanced" },
                send = { item, _, progress, _ ->
                    val plan = plans.getValue(item.displayName)
                    when (plan.kind) {
                        Kind.ALWAYS_FAILS -> throw plan.failure()
                        Kind.FLAKY -> {
                            val drops = dropsSoFar.getOrDefault(item.displayName, 0)
                            if (drops < plan.dropsBeforeSuccess) {
                                dropsSoFar[item.displayName] = drops + 1
                                progress.onConfirmed(drops + 1L) // further than ever before, every time
                                throw UploadUnavailable("The server could not be reached", IOException("reset"))
                            }
                        }
                        Kind.HEALTHY ->
                            if (randomDrops < MAX_RANDOM_DROPS && random.nextInt(100) == 0) {
                                randomDrops++
                                throw UploadUnavailable("The server could not be reached", IOException("reset"))
                            }
                    }
                    UploadResult.Stored("id-${item.id}")
                },
            )
        val loop = UploadQueueLoop(dao, { true }) { item, countAttempt -> processor.process(item, countAttempt) }
        while (runNumber < MAX_RUNS && dao.items.any { it.status.isWaiting }) {
            loop.run()
            runNumber++
        }

        assertTrue("seed $seed did not end in $MAX_RUNS runs", dao.items.none { it.status.isWaiting })
        for (item in dao.items) {
            val expected = if (plans.getValue(item.displayName).kind == Kind.ALWAYS_FAILS) UploadStatus.FAILED else UploadStatus.DONE
            assertEquals("seed $seed, ${item.displayName}", expected, item.status)
        }
    }

    @Test
    fun `whatever the items and the outages do, good items upload, bad ones fail and the queue always ends`() =
        runTest {
            repeat(SEEDS) { simulate(it + 1) }
        }

    private companion object {
        const val SEEDS = 60
        const val ITEMS = 300
        const val MAX_RUNS = 5000
        const val MAX_RANDOM_DROPS = 20
    }
}
