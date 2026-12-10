package com.gamebox.os

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class BackupPolicyManifestTest {
    @Test
    fun appDisablesSystemBackupAndTransferForPrivateGameContentAndCredentials() {
        val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element

        assertEquals("false", application.getAttributeNS(ANDROID_NAMESPACE, "allowBackup"))
        assertEquals(
            "@xml/backup_rules",
            application.getAttributeNS(ANDROID_NAMESPACE, "fullBackupContent"),
        )
        assertEquals(
            "@xml/data_extraction_rules",
            application.getAttributeNS(ANDROID_NAMESPACE, "dataExtractionRules"),
        )

        val legacyRules = parse("src/main/res/xml/backup_rules.xml")
        val extractionRules = parse("src/main/res/xml/data_extraction_rules.xml")
        assertExcludedEveryDomain(legacyRules, "full-backup-content")
        assertExcludedEveryDomain(extractionRules, "cloud-backup")
        assertExcludedEveryDomain(extractionRules, "device-transfer")
    }

    private fun assertExcludedEveryDomain(document: org.w3c.dom.Document, sectionName: String) {
        val section = document.getElementsByTagName(sectionName).item(0) as Element
        val excludedDomains = section.getElementsByTagName("exclude")
            .let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }
            .map { it.getAttribute("domain") }
        assertTrue("$sectionName must exclude every app-data domain", EXCLUDED_DOMAINS.all { it in excludedDomains })
    }

    private fun parse(path: String) = DocumentBuilderFactory.newInstance()
        .newDocumentBuilder()
        .parse(File(path))

    private companion object {
        const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
        val EXCLUDED_DOMAINS = setOf(
            "root", "file", "database", "sharedpref", "external",
            "device_root", "device_file", "device_database", "device_sharedpref",
        )
    }
}
