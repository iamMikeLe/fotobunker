package app.fotobunker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class BackupRulesTest {
    private val domains = setOf("root", "file", "database", "sharedpref", "external")

    private fun parse(path: String): Element =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File(path))
            .documentElement

    private fun excludedDomains(section: Element): Set<String> {
        val excludes = section.getElementsByTagName("exclude")
        return (0 until excludes.length).map { (excludes.item(it) as Element).getAttribute("domain") }.toSet()
    }

    private fun excludedBySection(root: Element): Map<String, Set<String>> =
        listOf("cloud-backup", "device-transfer").associateWith { name ->
            val section = root.getElementsByTagName(name)
            assertEquals("$name is declared once", 1, section.length)
            assertTrue("$name has no include", (section.item(0) as Element).getElementsByTagName("include").length == 0)
            excludedDomains(section.item(0) as Element)
        }

    @Test
    fun `the cloud copy and a phone transfer skip every storage area`() {
        val rules = parse("src/main/res/xml/data_extraction_rules.xml")
        excludedBySection(rules).forEach { (section, excluded) -> assertEquals(section, domains, excluded) }
    }

    @Test
    fun `the older backup rules skip every storage area`() {
        val rules = parse("src/main/res/xml/backup_rules.xml")
        assertEquals(domains, excludedDomains(rules))
        assertEquals(0, rules.getElementsByTagName("include").length)
    }

    @Test
    fun `the manifest points at both rule files and keeps backup off`() {
        val application = parse("src/main/AndroidManifest.xml").getElementsByTagName("application").item(0) as Element
        val android = "http://schemas.android.com/apk/res/android"
        assertEquals("false", application.getAttributeNS(android, "allowBackup"))
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
        assertEquals("@xml/backup_rules", application.getAttributeNS(android, "fullBackupContent"))
    }
}
