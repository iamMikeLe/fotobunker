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

    override suspend fun cachedCatalog(): PresetCatalog? {
        val preferences = dataStore.data.first()
        val list = preferences[CACHED] ?: return null
        return try {
            // A list saved before the default was kept has no default: Balanced stands in until the server answers.
            PresetCatalog(
                Json.decodeFromString(ListSerializer(OptimisePreset.serializer()), list),
                preferences[CACHED_DEFAULT] ?: BuiltInPresets.DEFAULT_NAME,
            )
        } catch (error: SerializationException) {
            null // a list from an older version of the app: ask the server again
        }
    }

    override suspend fun cacheCatalog(catalog: PresetCatalog) {
        dataStore.edit {
            it[CACHED] = Json.encodeToString(ListSerializer(OptimisePreset.serializer()), catalog.presets)
            it[CACHED_DEFAULT] = catalog.defaultName
        }
    }

    override suspend fun clear() {
        dataStore.edit {
            it.remove(SELECTED)
            it.remove(CACHED)
            it.remove(CACHED_DEFAULT)
        }
    }

    private companion object {
        val SELECTED = stringPreferencesKey("selected_preset")
        val CACHED = stringPreferencesKey("cached_presets")
        val CACHED_DEFAULT = stringPreferencesKey("cached_default_preset")
    }
}
