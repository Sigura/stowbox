// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

/** The restore mark of one backup on this phone (rules in docs/MANIFEST.md). */
sealed interface Mark {
    data class Incompatible(val reason: String) : Mark
    data object SignedDifferently : Mark
    data class NewerInstalled(val installedVersionCode: Long) : Mark
    data object SameInstalled : Mark
    data class OlderInstalled(val installedVersionCode: Long) : Mark
    data object NotInstalled : Mark
}

/** What restore needs to know about the installed copy of a package. */
data class InstalledVersion(val versionCode: Long, val signers: List<String>)

data class Check(val mark: Mark, val notes: List<String>) {
    /** Android will refuse these without root, so they are not offered for install. */
    val installable: Boolean get() = mark !is Mark.Incompatible && mark !is Mark.SignedDifferently && mark !is Mark.NewerInstalled

    /** Installing changes something on this phone: the app is missing or older. */
    val worthInstalling: Boolean get() = mark is Mark.NotInstalled || mark is Mark.OlderInstalled
}

object Compatibility {
    fun check(manifest: BackupManifest, device: DeviceInfo, installed: InstalledVersion?): Check {
        val notes = mutableListOf<String>()
        val phoneAbis = device.abis.joinToString(", ")

        val abiSplits = manifest.files.mapNotNull { ApkFacts.splitAbi(it.split) }.distinct()
        if (abiSplits.isNotEmpty() && abiSplits.none { it in device.abis }) {
            return Check(Mark.Incompatible("ABI splits: ${abiSplits.joinToString(", ")}; this phone: $phoneAbis"), notes)
        }
        if (manifest.nativeAbis.isNotEmpty() && manifest.nativeAbis.none { it in device.abis }) {
            return Check(Mark.Incompatible("native code for ${manifest.nativeAbis.joinToString(", ")}; this phone: $phoneAbis"), notes)
        }
        if (manifest.minSdk > device.sdk) {
            return Check(Mark.Incompatible("needs Android API ${manifest.minSdk}; this phone has ${device.sdk}"), notes)
        }

        val densities = manifest.files.mapNotNull { ApkFacts.splitDensityDpi(it.split) }
        if (densities.isNotEmpty() && device.densityDpi !in densities && manifest.device.densityDpi != device.densityDpi) {
            notes += "made for ${manifest.device.densityDpi} dpi, this phone ${device.densityDpi} dpi"
        }

        val mark = when {
            installed == null -> Mark.NotInstalled
            manifest.signers.isNotEmpty() && installed.signers.isNotEmpty() &&
                manifest.signers.sorted() != installed.signers.sorted() -> Mark.SignedDifferently
            installed.versionCode > manifest.versionCode -> Mark.NewerInstalled(installed.versionCode)
            installed.versionCode == manifest.versionCode -> Mark.SameInstalled
            else -> Mark.OlderInstalled(installed.versionCode)
        }
        return Check(mark, notes)
    }

    fun describe(mark: Mark): String = when (mark) {
        is Mark.Incompatible -> "Incompatible: ${mark.reason}"
        Mark.SignedDifferently -> "Signed differently from the installed app; Android won't install it over"
        is Mark.NewerInstalled -> "Newer version installed (${mark.installedVersionCode}); Android won't downgrade"
        Mark.SameInstalled -> "Same version installed"
        is Mark.OlderInstalled -> "Older version installed (${mark.installedVersionCode})"
        Mark.NotInstalled -> "Not installed"
    }
}
