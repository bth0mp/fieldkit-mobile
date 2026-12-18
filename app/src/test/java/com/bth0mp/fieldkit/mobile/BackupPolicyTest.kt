package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class BackupPolicyTest {
    private val src = File("src/main").takeIf { it.isDirectory } ?: File("app/src/main")
    private fun xml(file: String) = DocumentBuilderFactory.newInstance().apply {
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(File(src, file)).documentElement

    @Test fun legacyAndModernRulesAreBoundInManifest() {
        val app = xml("AndroidManifest.xml").getElementsByTagName("application").item(0) as Element
        assertEquals("false", app.getAttribute("android:allowBackup"))
        assertEquals("@xml/extraction", app.getAttribute("android:dataExtractionRules"))
        assertEquals("@xml/backup", app.getAttribute("android:fullBackupContent"))
        assertExcluded(xml("res/xml/backup.xml"))
    }

    @Test fun noPrivateSettingsOrNotesInCloudOrDeviceMigration() {
        val root = xml("res/xml/extraction.xml")
        for (mode in listOf("cloud-backup", "device-transfer")) {
            assertExcluded(root.getElementsByTagName(mode).item(0) as Element)
        }
    }

    private fun assertExcluded(root: Element) {
        val rows = root.getElementsByTagName("exclude")
        val domains = (0 until rows.length).map { rows.item(it) as Element }
            .filter { it.getAttribute("path") == "." }.map { it.getAttribute("domain") }
        for (domain in listOf("sharedpref", "database", "file", "root", "external")) {
            assertTrue("${root.tagName}: missing $domain exclusion", domain in domains)
        }
    }
}
