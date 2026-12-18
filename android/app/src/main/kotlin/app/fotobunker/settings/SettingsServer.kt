package app.fotobunker.settings

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.PresetsApi
import app.fotobunker.library.StorageSummary
import app.fotobunker.library.TimelineRepository
import app.fotobunker.session.SessionStore
import kotlinx.serialization.SerializationException
import java.io.IOException

data class PresetChoice(
    /** The server's name for it, as the preset store keeps it. */
    val name: String,
    val label: String,
)

data class PresetChoices(
    val presets: List<PresetChoice>,
    /** The name of the preset the admin chose as the default. */
    val serverDefault: String,
)

/** What the settings screen reads from the server. Both throw [IOException] when the server cannot be reached. */
interface SettingsServer {
    suspend fun presets(): PresetChoices

    suspend fun storage(): StorageSummary
}

class ApiSettingsServer(
    private val factory: ApiClientFactory,
    private val store: SessionStore,
    private val timeline: TimelineRepository,
) : SettingsServer {
    override suspend fun presets(): PresetChoices {
        val serverUrl = store.current()?.serverUrl ?: throw IOException("Signed out")
        try {
            val reply = factory.create(serverUrl, PresetsApi::class.java).listPresets()
            val body = reply.body()
            if (!reply.isSuccessful || body == null) throw IOException("The server answered ${reply.code()}")
            return PresetChoices(body.presets.map { PresetChoice(it.name.value, it.label) }, body.defaultPreset.value)
        } catch (error: SerializationException) {
            throw IOException("The server answered with something unexpected", error)
        }
    }

    override suspend fun storage(): StorageSummary = timeline.storage()
}
