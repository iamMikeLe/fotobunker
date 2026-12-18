package app.fotobunker.optimise

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val Context.presetDataStore: DataStore<Preferences> by preferencesDataStore(name = "presets")

/** Keeps the chosen preset and the last list from the server in DataStore. */
class DataStorePresetStore(
    context: Context,
) : PresetStore {
    private val dataStore = context.presetDataStore

    override suspend fun selectedName(): String? = dataStore.data.first()[SELECTED]

    override suspend fun setSelectedName(name: String) {
        dataStore.edit { it[SELECTED] = name }
    }

    override suspend fun cachedPresets(): List<OptimisePreset>? =
        dataStore.data.first()[CACHED]?.let {
            try {
                Json.decodeFromString(ListSerializer(OptimisePreset.serializer()), it)
            } catch (error: SerializationException) {
                null // a list from an older version of the app: ask the server again
            }
        }

    override suspend fun cachePresets(presets: List<OptimisePreset>) {
        dataStore.edit { it[CACHED] = Json.encodeToString(ListSerializer(OptimisePreset.serializer()), presets) }
    }

    private companion object {
        val SELECTED = stringPreferencesKey("selected_preset")
        val CACHED = stringPreferencesKey("cached_presets")
    }
}
