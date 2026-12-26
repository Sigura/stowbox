// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.stowbox.core.ApkFacts
import com.stowbox.core.DeviceInfo
import com.stowbox.core.Hex
import com.stowbox.core.PlayCertificate
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipFile

/** A user-installed app as the backup list shows it. */
data class InstalledApp(
    val packageName: String,
    val label: String,
    val versionName: String?,
    val versionCode: Long,
    val lastUpdateTime: Long,
    val sourceDir: String,
    /** The splits' file paths and, in the same order, their split names. */
    val splitPaths: List<String>,
    val splitNames: List<String>,
    val size: Long,
)

object InstalledApps {
    /** User apps only: no system apps, and no updated system apps either. Blocking: call off the main thread. */
    fun list(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        return installedPackages(pm)
            .mapNotNull { info -> info.applicationInfo?.takeIf { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }?.let { toApp(pm, info, it) } }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    fun get(context: Context, packageName: String): InstalledApp? {
        val pm = context.packageManager
        val info = packageInfo(pm, packageName, 0) ?: return null
        return info.applicationInfo?.let { toApp(pm, info, it) }
    }

    fun versionCode(context: Context, packageName: String): Long? =
        packageInfo(context.packageManager, packageName, 0)?.longVersionCodeCompat()

    private fun toApp(pm: PackageManager, info: PackageInfo, ai: ApplicationInfo): InstalledApp {
        val splits = ai.splitSourceDirs?.toList().orEmpty()
        val names = ai.splitNames?.toList().orEmpty()
        val size = (listOf(ai.sourceDir) + splits).sumOf { File(it).length() }
        return InstalledApp(
            packageName = info.packageName,
            label = ai.loadLabel(pm).toString(),
            versionName = info.versionName,
            versionCode = info.longVersionCodeCompat(),
            lastUpdateTime = info.lastUpdateTime,
            sourceDir = ai.sourceDir,
            splitPaths = splits,
            splitNames = if (names.size == splits.size) names else splits.map { splitNameFromFile(it) },
            size = size,
        )
    }

    private fun splitNameFromFile(path: String) = File(path).name.removePrefix("split_").removeSuffix(".apk")

    fun installer(context: Context, packageName: String): String? = try {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(packageName)
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    /** SHA-256 of each certificate the package's APK is signed with now (not past rotated keys). */
    fun signers(context: Context, packageName: String): List<String> = try {
        PackageInfoCompat.getSignatures(context.packageManager, packageName)
            .map { Hex.of(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }
            .sorted()
    } catch (e: PackageManager.NameNotFoundException) {
        emptyList()
    }

    /**
     * Play's certificate hash of the installed package's current signer, or null if it isn't installed or
     * the API is below 28. Play needs it to serve a key-rotated app an update that installs over this one.
     */
    fun playCertificateHash(context: Context, packageName: String): String? {
        if (Build.VERSION.SDK_INT < 28) return null
        val info = packageInfo(context.packageManager, packageName, PackageManager.GET_SIGNING_CERTIFICATES)?.signingInfo ?: return null
        val signer = if (info.hasMultipleSigners()) info.apkContentsSigners.lastOrNull() else info.signingCertificateHistory.lastOrNull()
        return signer?.let { PlayCertificate.hash(it.toByteArray()) }
    }

    fun sdkRange(context: Context, packageName: String): Pair<Int, Int> {
        val ai = packageInfo(context.packageManager, packageName, 0)?.applicationInfo ?: return 1 to 0
        return ai.minSdkVersion to ai.targetSdkVersion
    }

    /** ABIs of the native code inside the base APK, or none if it can't be read. */
    fun nativeAbis(apkPath: String): List<String> = try {
        ZipFile(apkPath).use { zip -> ApkFacts.nativeAbis(zip.entries().asSequence().map { it.name }) }
    } catch (e: IOException) {
        emptyList()
    }

    fun device(context: Context) = DeviceInfo(
        abis = Build.SUPPORTED_ABIS.toList(),
        densityDpi = context.resources.displayMetrics.densityDpi,
        sdk = Build.VERSION.SDK_INT,
        model = Build.MODEL.orEmpty(),
    )

    private fun installedPackages(pm: PackageManager): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }

    private fun packageInfo(pm: PackageManager, packageName: String, flags: Int): PackageInfo? = try {
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags)
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}

fun PackageInfo.longVersionCodeCompat(): Long = PackageInfoCompat.getLongVersionCode(this)
