package app.fotobunker.optimise

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** What the phone remembers about presets: the chosen name and the last list the server sent. */
interface PresetStore {
    /** The chosen preset's name; null until the person chooses one. */
    suspend fun selectedName(): String?

    suspend fun setSelectedName(name: String)

    suspend fun cachedPresets(): List<OptimisePreset>?

    suspend fun cachePresets(presets: List<OptimisePreset>)
}

/**
 * The preset to optimise with right now: the person's choice (Balanced until they choose), with the server's
 * values when it can be reached, else the last list it sent, else the built-in values.
 */
class CurrentPreset(
    private val store: PresetStore,
    /** Fetches the server's list; throws [IOException] when it cannot. */
    private val fetch: suspend () -> List<OptimisePreset>,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private var snapshot: Snapshot? = null

    suspend fun get(): OptimisePreset {
        val presets = fetchOrRemembered()
        val name = store.selectedName() ?: BuiltInPresets.DEFAULT_NAME
        return presets.firstOrNull { it.name == name }
            ?: presets.firstOrNull { it.name == BuiltInPresets.DEFAULT_NAME }
            ?: BuiltInPresets.balanced
    }

    // The server is asked at most every few minutes (a queue of photos reads this once each), and an unreachable one
    // is not asked again for a minute, so photos do not each wait for a timeout. Between asks, and when the server
    // cannot be reached, the last list is used. One caller asks at a time.
    private suspend fun fetchOrRemembered(): List<OptimisePreset> =
        lock.withLock {
            val recent = snapshot
            if (recent != null && nowMillis() < recent.validUntil) return recent.presets
            try {
                fetch().also {
                    store.cachePresets(it)
                    snapshot = Snapshot(it, nowMillis() + REFRESH_MILLIS)
                }
            } catch (error: IOException) {
                (store.cachedPresets() ?: BuiltInPresets.all).also {
                    snapshot = Snapshot(it, nowMillis() + RETRY_MILLIS)
                }
            }
        }

    private class Snapshot(
        val presets: List<OptimisePreset>,
        val validUntil: Long,
    )

    private companion object {
        const val REFRESH_MILLIS = 5 * 60_000L
        const val RETRY_MILLIS = 60_000L
    }
}
