package app.fotobunker.optimise

import java.io.IOException

/** What the phone remembers about presets: the chosen name and the last list the server sent. */
interface PresetStore {
    /** The chosen preset's name; null until the person chooses one. */
    suspend fun selectedName(): String?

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
    private var listed: List<OptimisePreset>? = null
    private var listedAt = 0L

    suspend fun get(): OptimisePreset {
        val presets = fetchOrRemembered()
        val name = store.selectedName() ?: BuiltInPresets.DEFAULT_NAME
        return presets.firstOrNull { it.name == name }
            ?: presets.firstOrNull { it.name == BuiltInPresets.DEFAULT_NAME }
            ?: BuiltInPresets.balanced
    }

    // The server is asked at most every few minutes (a queue of photos reads this once each); between asks, and when
    // it cannot be reached, the last list is used.
    private suspend fun fetchOrRemembered(): List<OptimisePreset> {
        val recent = listed
        if (recent != null && nowMillis() - listedAt < REFRESH_MILLIS) return recent
        return try {
            fetch().also {
                store.cachePresets(it)
                listed = it
                listedAt = nowMillis()
            }
        } catch (error: IOException) {
            store.cachedPresets() ?: BuiltInPresets.all
        }
    }

    private companion object {
        const val REFRESH_MILLIS = 5 * 60_000L
    }
}
