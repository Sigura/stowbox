// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestTest {
    private val sample = BackupManifest(
        createdAt = "2026-12-26T11:17:10Z",
        createdBy = CreatedBy(versionName = "0.1.0"),
        packageName = "org.example.notes",
        label = "Notes",
        versionName = "4.2.1",
        versionCode = 4021,
        installer = "com.android.vending",
        minSdk = 26,
        targetSdk = 35,
        signers = listOf("ab".repeat(32)),
        nativeAbis = listOf("arm64-v8a"),
        files = listOf(
            ManifestFile("base_org.example.notes_4021.apk", null, 10, "00".repeat(32)),
            ManifestFile("split_config.arm64_v8a_org.example.notes_4021.apk", "config.arm64_v8a", 5, "11".repeat(32)),
            ManifestFile("split_config.xxhdpi_org.example.notes_4021.apk", "config.xxhdpi", 3, "22".repeat(32)),
        ),
        device = DeviceInfo(listOf("arm64-v8a", "armeabi-v7a"), 420, 36, "Pixel 8"),
    )

    @Test
    fun roundTripKeepsEveryFieldAndSplitOrder() {
        val back = ManifestJson.decode(ManifestJson.encode(sample))
        assertEquals(sample, back)
        assertEquals(listOf(null, "config.arm64_v8a", "config.xxhdpi"), back.files.map { it.split })
        assertEquals(18L, back.totalSize)
    }

    @Test
    fun writesPackageKeyAndNulls() {
        val text = ManifestJson.encode(sample.copy(versionName = null, installer = null))
        assertTrue(text, text.contains("\"package\": \"org.example.notes\""))
        assertTrue(text, text.contains("\"versionName\": null"))
        assertTrue(text, text.contains("\"installer\": null"))
    }

    @Test
    fun ignoresUnknownFields() {
        val text = ManifestJson.encode(sample).replaceFirst("{", "{\n  \"futureField\": [1, 2],")
        assertEquals(sample, ManifestJson.decode(text))
    }

    @Test
    fun refusesNewerFormatNamingIt() {
        val text = ManifestJson.encode(sample).replace("\"format\": 1", "\"format\": 2")
        val e = assertThrows(ManifestException::class.java) { ManifestJson.decode(text) }
        assertTrue(e.message, e.message!!.contains("format 2"))
    }

    @Test
    fun refusesBrokenInput() {
        assertThrows(ManifestException::class.java) { ManifestJson.decode("not json") }
        assertThrows(ManifestException::class.java) { ManifestJson.decode("[1]") }
        assertThrows(ManifestException::class.java) { ManifestJson.decode("{\"versionCode\": 1}") }
        assertThrows(ManifestException::class.java) { ManifestJson.decode("{\"format\": 1, \"package\": \"a\"}") }
        val twoBases = ManifestJson.encode(sample.copy(files = sample.files.map { it.copy(split = null) }))
        assertThrows(ManifestException::class.java) { ManifestJson.decode(twoBases) }
    }

    @Test
    fun baseIsTheFileWithoutSplitName() {
        assertEquals("base_org.example.notes_4021.apk", sample.base?.name)
        assertNull(sample.copy(files = emptyList()).base)
    }
}
