package app.fotobunker.optimise

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** The server's presets and the one the admin made the default. */
data class PresetCatalog(
    val presets: List<OptimisePreset>,
    val defaultName: String,
)

/** What the phone remembers about presets: the chosen name and the last list the server sent. */
interface PresetStore {
    /** The chosen preset's name; null until the person chooses one. */
    suspend fun selectedName(): String?

    suspend fun setSelectedName(name: String)

    suspend fun cachedCatalog(): PresetCatalog?

    suspend fun cacheCatalog(catalog: PresetCatalog)

    /** Forgets the choice and the remembered list. */
    suspend fun clear()
}

/**
 * The preset to optimise with right now: the person's choice (the server's default until they choose, Balanced when none is known), with the server's
 * values when it can be reached, else the last list it sent, else the built-in values.
 */
class CurrentPreset(
    private val store: PresetStore,
    /** Fetches the server's list and default; throws [IOException] when it cannot. */
    private val fetch: suspend () -> PresetCatalog,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private var snapshot: Snapshot? = null

    /** Forgets the choice, the remembered list and the copy in memory; the next [get] asks the server. */
    suspend fun reset() {
        lock.withLock {
            snapshot = null
            store.clear()
        }
    }

    suspend fun get(): OptimisePreset {
        val catalog = fetchOrRemembered()
        val presets = catalog.presets
        val name = store.selectedName() ?: catalog.defaultName
        return presets.firstOrNull { it.name == name }
            ?: presets.firstOrNull { it.name == BuiltInPresets.DEFAULT_NAME }
            ?: BuiltInPresets.balanced
    }

    // The server is asked at most every few minutes (a queue of photos reads this once each), and an unreachable one
    // is not asked again for a minute, so photos do not each wait for a timeout. Between asks, and when the server
    // cannot be reached, the last list is used. One caller asks at a time.
    private suspend fun fetchOrRemembered(): PresetCatalog =
        lock.withLock {
            val recent = snapshot
            if (recent != null && nowMillis() < recent.validUntil) return recent.catalog
            try {
                fetch().also {
                    store.cacheCatalog(it)
                    snapshot = Snapshot(it, nowMillis() + REFRESH_MILLIS)
                }
            } catch (error: IOException) {
                (store.cachedCatalog() ?: BuiltInPresets.catalog).also {
                    snapshot = Snapshot(it, nowMillis() + RETRY_MILLIS)
                }
            }
        }

    private class Snapshot(
        val catalog: PresetCatalog,
        val validUntil: Long,
    )

    private companion object {
        const val REFRESH_MILLIS = 5 * 60_000L
        const val RETRY_MILLIS = 60_000L
    }
}
