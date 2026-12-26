// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupNamesTest {
    @Test
    fun names() {
        assertEquals("base_org.example.notes_4021.apk", BackupNames.base("org.example.notes", 4021))
        assertEquals(
            "split_config.arm64_v8a_org.example.notes_4021.apk",
            BackupNames.split("split_config.arm64_v8a.apk", "org.example.notes", 4021),
        )
        assertEquals("manifest_org.example.notes_4021.json", BackupNames.manifest("org.example.notes", 4021))
    }

    @Test
    fun parsesManifestNameWithUnderscoreInPackage() {
        assertEquals(BackupNames.Key("org.my_app", 7), BackupNames.parseManifest("manifest_org.my_app_7.json"))
        val big = 9_000_000_000_000L
        assertEquals(BackupNames.Key("a.b", big), BackupNames.parseManifest(BackupNames.manifest("a.b", big)))
    }

    @Test
    fun rejectsOtherNames() {
        assertNull(BackupNames.parseManifest("base_org.example_1.apk"))
        assertNull(BackupNames.parseManifest("manifest_org.example.json"))
        assertNull(BackupNames.parseManifest("manifest_org.example_1a.json"))
        assertNull(BackupNames.parseManifest("manifest__1.json"))
        assertNull(BackupNames.parseManifest("manifest_org.example_.json"))
    }
}
