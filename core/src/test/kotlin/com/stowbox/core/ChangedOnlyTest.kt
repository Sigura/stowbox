// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import com.stowbox.core.ChangedOnly.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangedOnlyTest {
    private val pkg = "org.example.notes"
    private val manifest = BackupManifest(
        createdAt = "2026-12-26T11:17:10Z",
        createdBy = CreatedBy(versionName = "0.1.0"),
        packageName = pkg,
        label = "Notes",
        versionCode = 7,
        files = listOf(
            ManifestFile(BackupNames.base(pkg, 7), null, 100, "00".repeat(32)),
            ManifestFile(BackupNames.split("split_config.en.apk", pkg, 7), "config.en", 20, "11".repeat(32)),
        ),
        device = DeviceInfo(listOf("arm64-v8a"), 420, 36),
    )
    private val complete = mapOf(
        BackupNames.manifest(pkg, 7) to 500L,
        BackupNames.base(pkg, 7) to 100L,
        BackupNames.split("split_config.en.apk", pkg, 7) to 20L,
    )

    private fun decide(sizes: Map<String, Long>, text: String = ManifestJson.encode(manifest), version: Long = 7) =
        ChangedOnly.decide(pkg, version, sizes) { text }

    @Test
    fun skipsCompleteBackup() {
        assertEquals(Decision.Skip("version 7 is already backed up"), decide(complete))
    }

    @Test
    fun backsUpNewVersionEvenWhenOlderExists() {
        val d = decide(complete, version = 8)
        assertTrue(d is Decision.BackUp)
        assertEquals("no backup of version 8 yet", d.reason)
    }

    @Test
    fun backsUpWhenAFileIsMissingOrHasAnotherSize() {
        val missing = decide(complete - BackupNames.split("split_config.en.apk", pkg, 7))
        assertEquals(Decision.BackUp("split_config.en_org.example.notes_7.apk is missing"), missing)
        val short = decide(complete + (BackupNames.base(pkg, 7) to 99L))
        assertEquals(Decision.BackUp("base_org.example.notes_7.apk is 99 bytes, the manifest says 100"), short)
    }

    @Test
    fun unknownSizeCountsAsPresent() {
        assertTrue(decide(complete + (BackupNames.base(pkg, 7) to -1L)) is Decision.Skip)
    }

    @Test
    fun backsUpWhenManifestIsBrokenOrForAnotherApp() {
        val broken = decide(complete, text = "{")
        assertTrue(broken is Decision.BackUp && broken.reason.startsWith("manifest_org.example.notes_7.json is unreadable"))
        val other = decide(complete, text = ManifestJson.encode(manifest.copy(packageName = "org.other")))
        assertEquals(Decision.BackUp("manifest_org.example.notes_7.json describes org.other 7"), other)
    }

    @Test
    fun readsManifestOnlyWhenItExists() {
        var reads = 0
        ChangedOnly.decide(pkg, 7, emptyMap()) { reads++; "" }
        assertEquals(0, reads)
    }

    @Test
    fun pruneKeepsTheNewestVersionsOfEachPackage() {
        val versions = listOf(7L, 9L, 8L).map { manifest.copy(versionCode = it) } + manifest.copy(packageName = "org.other", versionCode = 1)
        assertEquals(listOf(7L), Prune.oldVersions(versions, keep = 2).map { it.versionCode })
        assertEquals(listOf(8L, 7L), Prune.oldVersions(versions, keep = 1).map { it.versionCode })
        assertEquals(emptyList<BackupManifest>(), Prune.oldVersions(versions, keep = 3))
    }

    @Test
    fun pruneDeletesTheManifestFirst() {
        assertEquals(
            listOf(BackupNames.manifest(pkg, 7), BackupNames.base(pkg, 7), BackupNames.split("split_config.en.apk", pkg, 7)),
            Prune.fileNames(manifest),
        )
    }
}
