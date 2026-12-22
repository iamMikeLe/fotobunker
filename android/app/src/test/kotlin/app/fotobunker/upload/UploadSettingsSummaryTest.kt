package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Test

class UploadSettingsSummaryTest {
    @Test
    fun `the defaults read as Wi-Fi only with backup off`() {
        assertEquals(
            listOf(SummaryPart.WIFI_ONLY, SummaryPart.BACKUP_OFF),
            summaryParts(UploadSettings(), backupActive = false),
        )
    }

    @Test
    fun `every rule that is on is named, in a fixed order`() {
        val settings = UploadSettings(wifiOnly = true, chargingOnlyForVideos = true, autoBackup = true)

        assertEquals(
            listOf(SummaryPart.WIFI_ONLY, SummaryPart.VIDEOS_WHILE_CHARGING, SummaryPart.BACKUP_ON),
            summaryParts(settings, backupActive = true),
        )
    }

    @Test
    fun `any network is named when Wi-Fi only is off`() {
        assertEquals(
            listOf(SummaryPart.ANY_NETWORK, SummaryPart.BACKUP_OFF),
            summaryParts(UploadSettings(wifiOnly = false), backupActive = false),
        )
    }

    @Test
    fun `backup counts as off when the photo access is gone`() {
        assertEquals(
            SummaryPart.BACKUP_OFF,
            summaryParts(UploadSettings(autoBackup = true), backupActive = false).last(),
        )
    }
}
