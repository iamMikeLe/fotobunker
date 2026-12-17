package app.fotobunker.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.fotobunker.api.generated.model.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.util.Base64
import java.util.UUID

/** Keeps the session as one encrypted value in DataStore, so it survives a restart. */
class DataStoreSessionStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SessionCipher,
) : SessionStore {
    @Serializable
    private class Stored(
        val serverUrl: String,
        val accessToken: String,
        val refreshToken: String,
        val userId: String,
        val role: String,
    )

    override val session: Flow<Session?> = dataStore.data.map { decode(it[KEY]) }

    override suspend fun current(): Session? = session.first()

    override suspend fun save(session: Session) {
        val stored = Stored(session.serverUrl, session.accessToken, session.refreshToken, session.userId.toString(), session.role.value)
        val encrypted = cipher.encrypt(Json.encodeToString(Stored.serializer(), stored).toByteArray())
        dataStore.edit { it[KEY] = Base64.getEncoder().encodeToString(encrypted) }
    }

    override suspend fun clear() {
        dataStore.edit { it.remove(KEY) }
    }

    // A value that cannot be decrypted (key lost after a restore, say) counts as signed out.
    private fun decode(encoded: String?): Session? {
        if (encoded == null) return null
        return try {
            val plain = cipher.decrypt(Base64.getDecoder().decode(encoded))
            val stored = Json.decodeFromString(Stored.serializer(), String(plain))
            Session(
                stored.serverUrl,
                stored.accessToken,
                stored.refreshToken,
                UUID.fromString(stored.userId),
                Role.decode(stored.role) ?: return null,
            )
        } catch (error: GeneralSecurityException) {
            null
        } catch (error: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("session")
    }
}
