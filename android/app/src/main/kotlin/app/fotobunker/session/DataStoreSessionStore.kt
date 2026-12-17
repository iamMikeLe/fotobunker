package app.fotobunker.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.fotobunker.api.generated.model.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.Base64
import java.util.Optional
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

    // The decrypted session, so each request does not go through the Keystore. Null until first read.
    @Volatile
    private var cached: Optional<Session>? = null

    override val session: Flow<Session?> =
        dataStore.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { decode(it[KEY]) }

    override suspend fun current(): Session? {
        val known = cached ?: Optional.ofNullable(session.first()).also { cached = it }
        return known.orElse(null)
    }

    override suspend fun save(session: Session) {
        val stored = Stored(session.serverUrl, session.accessToken, session.refreshToken, session.userId.toString(), session.role.value)
        val encrypted = cipher.encrypt(Json.encodeToString(Stored.serializer(), stored).toByteArray())
        dataStore.edit { it[KEY] = Base64.getEncoder().encodeToString(encrypted) }
        cached = Optional.of(session)
    }

    override suspend fun clear() {
        dataStore.edit { it.remove(KEY) }
        cached = Optional.empty()
    }

    // A value that cannot be decrypted (key lost after a restore, say) counts as signed out; the broken key goes too.
    private fun discard(): Session? {
        try {
            cipher.discardKey()
        } catch (error: GeneralSecurityException) {
            // Nothing more to do: the next sign-in tries again.
        } catch (error: ProviderException) {
            // Same.
        }
        return null
    }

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
            discard()
        } catch (error: ProviderException) {
            discard()
        } catch (error: IllegalArgumentException) {
            discard()
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("session")
    }
}
