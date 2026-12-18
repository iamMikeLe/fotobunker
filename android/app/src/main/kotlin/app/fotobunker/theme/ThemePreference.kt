package app.fotobunker.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** What the person picked in Settings; [SYSTEM] follows the phone's light or dark setting. */
enum class ThemeChoice { SYSTEM, LIGHT, DARK, SAND }

/** The theme to draw with, given the person's choice and whether the phone is in dark mode. */
fun ThemeChoice.resolve(systemIsDark: Boolean): AppTheme =
    when (this) {
        ThemeChoice.SYSTEM -> if (systemIsDark) AppTheme.DARK else AppTheme.LIGHT
        ThemeChoice.LIGHT -> AppTheme.LIGHT
        ThemeChoice.DARK -> AppTheme.DARK
        ThemeChoice.SAND -> AppTheme.SAND
    }

interface ThemeStore {
    val choice: Flow<ThemeChoice>

    suspend fun set(choice: ThemeChoice)
}

private val Context.themeDataStore: DataStore<Preferences> by preferencesDataStore(name = "theme")

class DataStoreThemeStore(
    context: Context,
) : ThemeStore {
    private val dataStore = context.themeDataStore

    // A name from a newer version of the app, or none yet, follows the system.
    override val choice: Flow<ThemeChoice> =
        dataStore.data
            .map { preferences -> ThemeChoice.entries.firstOrNull { it.name == preferences[CHOICE] } ?: ThemeChoice.SYSTEM }
            // A store that cannot be read leaves the app on the system theme rather than without one.
            .catch { if (it is IOException) emit(ThemeChoice.SYSTEM) else throw it }

    override suspend fun set(choice: ThemeChoice) {
        dataStore.edit { it[CHOICE] = choice.name }
    }

    private companion object {
        val CHOICE = stringPreferencesKey("theme_choice")
    }
}
