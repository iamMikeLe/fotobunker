package app.fotobunker.session

import android.security.keystore.KeyPermanentlyInvalidatedException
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import java.util.Base64
import java.util.Optional
import java.util.UUID
import javax.crypto.AEADBadTagException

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

    // One lock for the first read, save and clear, so a slow first read cannot overwrite a newer session.
    private val mutex = Mutex()

    override suspend fun current(): Session? = (cached ?: mutex.withLock { loaded() }).orElse(null)

    // Call with the mutex held. A read that fails counts as no session for this call only, and is tried again.
    private suspend fun loaded(): Optional<Session> {
        cached?.let { return it }
        val preferences =
            try {
                dataStore.data.first()
            } catch (error: IOException) {
                return Optional.empty()
            }
        return Optional.ofNullable(decode(preferences[KEY])).also { cached = it }
    }

    override suspend fun save(session: Session) {
        val encoded = encode(session)
        mutex.withLock { write(session, encoded) }
    }

    // Encrypts first, so a failing Keystore changes nothing.
    private fun encode(session: Session): String {
        val stored = Stored(session.serverUrl, session.accessToken, session.refreshToken, session.userId.toString(), session.role.value)
        return Base64.getEncoder().encodeToString(cipher.encrypt(Json.encodeToString(Stored.serializer(), stored).toByteArray()))
    }

    private suspend fun write(
        session: Session?,
        encoded: String?,
    ) {
        dataStore.edit { if (encoded == null) it.remove(KEY) else it[KEY] = encoded }
        cached = Optional.ofNullable(session)
    }

    override suspend fun replaceIfCurrent(
        expected: Session,
        new: Session?,
    ): Boolean {
        val encoded = new?.let(::encode)
        return mutex.withLock {
            if (loaded().orElse(null) != expected) return false
            write(new, encoded)
            true
        }
    }

    override suspend fun clear() {
        mutex.withLock { write(null, null) }
    }

    // A value that cannot be decrypted counts as signed out for that read. The key is deleted only when it is
    // certainly unusable (lost after a restore, invalidated); any other Keystore error may pass.
    private fun discard(error: Exception): Session? {
        if (!isKeyBroken(error) && !isKeyBroken(error.cause)) return null
        try {
            cipher.discardKey()
        } catch (error: GeneralSecurityException) {
            // Nothing more to do: the next sign-in tries again.
        } catch (error: ProviderException) {
            // Same.
        }
        return null
    }

    private fun isKeyBroken(error: Throwable?) =
        error is AEADBadTagException || error is KeyPermanentlyInvalidatedException || error is UnrecoverableKeyException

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
            discard(error)
        } catch (error: ProviderException) {
            discard(error)
        } catch (error: IllegalArgumentException) {
            null // the stored value is damaged; the next sign-in overwrites it
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("session")
    }
}
