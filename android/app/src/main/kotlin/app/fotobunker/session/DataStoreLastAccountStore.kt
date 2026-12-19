package app.fotobunker.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import java.util.UUID

class DataStoreLastAccountStore(
    private val dataStore: DataStore<Preferences>,
) : LastAccountStore {
    override suspend fun get(): Account? {
        val stored = dataStore.data.first()[KEY] ?: return null
        val userId = runCatching { UUID.fromString(stored.substringBefore(' ')) }.getOrNull() ?: return null
        return Account(stored.substringAfter(' '), userId)
    }

    override suspend fun set(account: Account) {
        dataStore.edit { it[KEY] = "${account.userId} ${account.serverUrl}" }
    }

    private companion object {
        val KEY = stringPreferencesKey("last_account")
    }
}
