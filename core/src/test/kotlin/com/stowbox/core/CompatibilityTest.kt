// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompatibilityTest {
    private val pkg = "org.example"
    private val phone = DeviceInfo(listOf("arm64-v8a", "armeabi-v7a", "armeabi"), 560, 34)

    private fun manifest(
        splits: List<String> = emptyList(),
        nativeAbis: List<String> = emptyList(),
        minSdk: Int = 26,
        versionCode: Long = 10,
        signers: List<String> = listOf("aa"),
        madeOnDpi: Int = 420,
    ) = BackupManifest(
        createdAt = "2026-12-26T00:00:00Z",
        createdBy = CreatedBy(versionName = "0.1.0"),
        packageName = pkg,
        label = "Example",
        versionCode = versionCode,
        minSdk = minSdk,
        signers = signers,
        nativeAbis = nativeAbis,
        files = listOf(ManifestFile(BackupNames.base(pkg, versionCode), null, 1, "00")) +
            splits.map { ManifestFile("split_${it}_${pkg}_$versionCode.apk", it, 1, "00") },
        device = DeviceInfo(listOf("x86_64"), madeOnDpi, 34),
    )

    @Test
    fun abiSplitsForAnotherArchitectureAreIncompatible() {
        val c = Compatibility.check(manifest(splits = listOf("config.x86_64", "config.xxhdpi")), phone, null)
        assertEquals(Mark.Incompatible("ABI splits: x86_64; this phone: arm64-v8a, armeabi-v7a, armeabi"), c.mark)
        assertFalse(c.installable)
    }

    @Test
    fun anyMatchingAbiSplitIsEnough() {
        val c = Compatibility.check(manifest(splits = listOf("config.armeabi_v7a")), phone, null)
        assertEquals(Mark.NotInstalled, c.mark)
        assertTrue(c.installable)
    }

    @Test
    fun nativeCodeInBaseMustMatch() {
        assertTrue(Compatibility.check(manifest(nativeAbis = listOf("x86")), phone, null).mark is Mark.Incompatible)
        assertEquals(Mark.NotInstalled, Compatibility.check(manifest(nativeAbis = listOf("x86", "arm64-v8a")), phone, null).mark)
    }

    @Test
    fun minSdkAbovePhone() {
        assertEquals(
            Mark.Incompatible("needs Android API 35; this phone has 34"),
            Compatibility.check(manifest(minSdk = 35), phone, null).mark,
        )
    }

    @Test
    fun missingDensitySplitIsANoteNotAMark() {
        val c = Compatibility.check(manifest(splits = listOf("config.xxhdpi")), phone, null)
        assertEquals(Mark.NotInstalled, c.mark)
        assertEquals(listOf("made for 420 dpi, this phone 560 dpi"), c.notes)
        assertEquals(emptyList<String>(), Compatibility.check(manifest(), phone, null).notes)
    }

    @Test
    fun installedVersions() {
        val m = manifest(versionCode = 10)
        assertEquals(Mark.SameInstalled, Compatibility.check(m, phone, InstalledVersion(10, listOf("aa"))).mark)
        assertEquals(Mark.OlderInstalled(9), Compatibility.check(m, phone, InstalledVersion(9, listOf("aa"))).mark)
        val newer = Compatibility.check(m, phone, InstalledVersion(11, listOf("aa")))
        assertEquals(Mark.NewerInstalled(11), newer.mark)
        assertFalse(newer.installable)
    }

    @Test
    fun signerMismatchBeatsVersion() {
        val c = Compatibility.check(manifest(), phone, InstalledVersion(9, listOf("bb")))
        assertEquals(Mark.SignedDifferently, c.mark)
        assertFalse(c.installable)
        // A Play download has no signers yet; it is not marked.
        assertEquals(Mark.OlderInstalled(9), Compatibility.check(manifest(signers = emptyList()), phone, InstalledVersion(9, listOf("bb"))).mark)
    }

    @Test
    fun onlyMissingOrOlderAreWorthInstalling() {
        val m = manifest(versionCode = 10)
        assertTrue(Compatibility.check(m, phone, null).worthInstalling)
        assertTrue(Compatibility.check(m, phone, InstalledVersion(9, listOf("aa"))).worthInstalling)
        assertFalse(Compatibility.check(m, phone, InstalledVersion(10, listOf("aa"))).worthInstalling)
        assertFalse(Compatibility.check(m, phone, InstalledVersion(11, listOf("aa"))).worthInstalling)
        assertFalse(Compatibility.check(manifest(minSdk = 40), phone, null).worthInstalling)
    }

    @Test
    fun incompatibleBeatsInstalledState() {
        val c = Compatibility.check(manifest(minSdk = 40), phone, InstalledVersion(10, listOf("bb")))
        assertTrue(c.mark is Mark.Incompatible)
    }
}
