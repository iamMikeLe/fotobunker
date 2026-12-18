package app.fotobunker.settings

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.library.StorageSummary
import app.fotobunker.library.TimelineRepository
import app.fotobunker.optimise.PresetCatalog
import app.fotobunker.optimise.PresetModule
import app.fotobunker.session.SessionStore
import java.io.IOException

/** What the settings screen reads from the server. Both throw [IOException] when the server cannot be reached. */
interface SettingsServer {
    suspend fun presets(): PresetCatalog

    suspend fun storage(): StorageSummary
}

class ApiSettingsServer(
    private val factory: ApiClientFactory,
    private val store: SessionStore,
    private val timeline: TimelineRepository,
) : SettingsServer {
    override suspend fun presets(): PresetCatalog = PresetModule.fetchPresets(factory, store)

    override suspend fun storage(): StorageSummary = timeline.storage()
}
