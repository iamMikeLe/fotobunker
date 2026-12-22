package app.fotobunker.upload

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The upload rules. They live here until the settings screen takes them over. */
data class UploadSettings(
    val wifiOnly: Boolean = true,
    val chargingOnlyForVideos: Boolean = false,
    val autoBackup: Boolean = false,
    /** Whether the panel with these switches on the upload screen is expanded. */
    val switchesPanelOpen: Boolean = false,
)

interface UploadSettingsStore {
    val settings: Flow<UploadSettings>

    suspend fun current(): UploadSettings = settings.first()

    suspend fun setWifiOnly(enabled: Boolean)

    suspend fun setChargingOnlyForVideos(enabled: Boolean)

    suspend fun setAutoBackup(enabled: Boolean)

    suspend fun setSwitchesPanelOpen(open: Boolean)

    /** The highest `MediaStore` id of the [collection] ("images" or "video") the backup scan has seen. */
    suspend fun backupWatermark(collection: String): Long

    suspend fun setBackupWatermark(
        collection: String,
        id: Long,
    )

    /** The `MediaStore` version the bookmarks were made with. */
    suspend fun backupVersion(): String?

    suspend fun setBackupVersion(version: String)

    /** Turns camera backup off and forgets the bookmarks, so a later backup starts from the camera folder's start. */
    suspend fun resetBackup()
}

private val Context.uploadSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "upload_settings")

class DataStoreUploadSettings(
    private val dataStore: DataStore<Preferences>,
) : UploadSettingsStore {
    constructor(context: Context) : this(context.uploadSettingsDataStore)

    override val settings: Flow<UploadSettings> =
        dataStore.data.map {
            UploadSettings(
                wifiOnly = it[WIFI_ONLY] ?: true,
                chargingOnlyForVideos = it[CHARGING_ONLY_VIDEOS] ?: false,
                autoBackup = it[AUTO_BACKUP] ?: false,
                switchesPanelOpen = it[SWITCHES_PANEL_OPEN] ?: false,
            )
        }

    override suspend fun setWifiOnly(enabled: Boolean) {
        dataStore.edit { it[WIFI_ONLY] = enabled }
    }

    override suspend fun setChargingOnlyForVideos(enabled: Boolean) {
        dataStore.edit { it[CHARGING_ONLY_VIDEOS] = enabled }
    }

    override suspend fun setAutoBackup(enabled: Boolean) {
        dataStore.edit { it[AUTO_BACKUP] = enabled }
    }

    override suspend fun setSwitchesPanelOpen(open: Boolean) {
        dataStore.edit { it[SWITCHES_PANEL_OPEN] = open }
    }

    override suspend fun backupWatermark(collection: String): Long =
        dataStore.data.first()[longPreferencesKey("backup_watermark_$collection")] ?: 0L

    override suspend fun setBackupWatermark(
        collection: String,
        id: Long,
    ) {
        dataStore.edit { it[longPreferencesKey("backup_watermark_$collection")] = id }
    }

    // One edit, so a crash cannot leave backup off with old bookmarks, or the reverse.
    override suspend fun resetBackup() {
        dataStore.edit {
            it[AUTO_BACKUP] = false
            it.remove(longPreferencesKey("backup_watermark_images"))
            it.remove(longPreferencesKey("backup_watermark_video"))
        }
    }

    override suspend fun backupVersion(): String? = dataStore.data.first()[BACKUP_VERSION]

    override suspend fun setBackupVersion(version: String) {
        dataStore.edit { it[BACKUP_VERSION] = version }
    }

    private companion object {
        val BACKUP_VERSION = stringPreferencesKey("backup_version")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val CHARGING_ONLY_VIDEOS = booleanPreferencesKey("charging_only_videos")
        val AUTO_BACKUP = booleanPreferencesKey("auto_backup")
        val SWITCHES_PANEL_OPEN = booleanPreferencesKey("switches_panel_open")
    }
}
