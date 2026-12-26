// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

object ApkFacts {
    /** ABI names Android uses in `lib/<abi>/` and in `Build.SUPPORTED_ABIS`. */
    val KNOWN_ABIS = listOf("armeabi", "armeabi-v7a", "arm64-v8a", "x86", "x86_64", "mips", "mips64", "riscv64")

    /** The ABIs a base APK carries native code for, from its zip entry names. */
    fun nativeAbis(entryNames: Sequence<String>): List<String> =
        entryNames
            .filter { it.startsWith("lib/") && it.endsWith(".so") }
            .mapNotNull { it.split('/').getOrNull(1) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .toList()

    /** The ABI of an ABI split such as `config.arm64_v8a`, in `Build.SUPPORTED_ABIS` spelling, or null. */
    fun splitAbi(splitName: String?): String? {
        val qualifier = splitName?.substringAfterLast("config.", missingDelimiterValue = "")?.takeIf { it.isNotEmpty() } ?: return null
        val abi = qualifier.replace('_', '-').let { if (it == "x86-64") "x86_64" else it }
        return abi.takeIf { it in KNOWN_ABIS }
    }

    /** The density of a split such as `config.xxhdpi`, in dpi, or null. */
    fun splitDensityDpi(splitName: String?): Int? {
        val qualifier = splitName?.substringAfterLast("config.", missingDelimiterValue = "") ?: return null
        return DENSITIES[qualifier]
    }

    private val DENSITIES = mapOf(
        "ldpi" to 120, "mdpi" to 160, "tvdpi" to 213, "hdpi" to 240,
        "xhdpi" to 320, "xxhdpi" to 480, "xxxhdpi" to 640,
    )
}
