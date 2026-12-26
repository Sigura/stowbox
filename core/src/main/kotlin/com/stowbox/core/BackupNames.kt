// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

/** File names in the flat backup folder: `<stem>_<package>_<versionCode>.<ext>` (docs/MANIFEST.md). */
object BackupNames {
    const val BASE_STEM = "base"
    private const val MANIFEST_PREFIX = "manifest_"
    private const val MANIFEST_EXT = ".json"

    fun suffix(packageName: String, versionCode: Long) = "_${packageName}_$versionCode"

    fun base(packageName: String, versionCode: Long) = BASE_STEM + suffix(packageName, versionCode) + ".apk"

    /** [deviceFileName] is the split's file name on the phone, e.g. `split_config.arm64_v8a.apk`. */
    fun split(deviceFileName: String, packageName: String, versionCode: Long): String =
        deviceFileName.removeSuffix(".apk") + suffix(packageName, versionCode) + ".apk"

    fun manifest(packageName: String, versionCode: Long) = MANIFEST_PREFIX + packageName + "_" + versionCode + MANIFEST_EXT

    data class Key(val packageName: String, val versionCode: Long)

    /** The package and versionCode of a manifest file name, or null if [name] isn't one. */
    fun parseManifest(name: String): Key? {
        if (!name.startsWith(MANIFEST_PREFIX) || !name.endsWith(MANIFEST_EXT)) return null
        val middle = name.substring(MANIFEST_PREFIX.length, name.length - MANIFEST_EXT.length)
        // Package names may contain '_'; the versionCode never does.
        val cut = middle.lastIndexOf('_')
        if (cut <= 0 || cut == middle.length - 1) return null
        val code = middle.substring(cut + 1)
        if (!code.all { it in '0'..'9' }) return null
        return Key(middle.substring(0, cut), code.toLongOrNull() ?: return null)
    }

    fun isPartial(name: String) = name.startsWith(".") && name.endsWith(".part")

    fun partial(name: String) = ".$name.part"
}
