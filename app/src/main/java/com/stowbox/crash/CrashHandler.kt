// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.crash

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
import com.stowbox.BuildConfig
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.system.exitProcess

/**
 * Last-resort handler for uncaught exceptions: the report goes to a file first, then the crash
 * screen opens in its own `:crash` process and this one ends. If Android doesn't let the screen
 * open (the app was in the background), the next launch shows it.
 */
object CrashHandler {
    private const val TAG = "Stowbox"
    private const val PENDING = "crash_pending.txt"
    private const val LAST = "last_crash.txt"
    private const val SETTINGS_FILE = "datastore/settings.preferences_pb"

    /** Strings that must never reach a report (the Play token, M5); set by the code that holds them. */
    @Volatile
    var secrets: () -> List<String> = { emptyList() }

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try {
                Log.e(TAG, "Uncaught exception in ${thread.name}", e)
                File(app.filesDir, PENDING).writeText(report(thread, e))
                app.startActivity(
                    Intent(app, CrashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                )
            } catch (t: Throwable) {
                // Couldn't show our screen: let the system handle it as usual.
                previous?.uncaughtException(thread, e)
                return@setDefaultUncaughtExceptionHandler
            }
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
    }

    fun isCrashProcess(context: Context): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            runCatching { File("/proc/self/cmdline").readText().trimEnd('\u0000') }.getOrDefault("")
        }
        return name.endsWith(":crash")
    }

    fun hasPending(context: Context): Boolean = File(context.filesDir, PENDING).exists()

    /** The report to show; marks it as seen, so a normal launch doesn't open the crash screen again. */
    fun takeReport(context: Context): String? {
        val pending = File(context.filesDir, PENDING)
        val last = File(context.filesDir, LAST)
        return try {
            if (pending.exists()) {
                last.delete()
                if (!pending.renameTo(last)) pending.copyTo(last, overwrite = true).also { pending.delete() }
            }
            if (last.exists()) last.readText() else null
        } catch (e: java.io.IOException) {
            null
        }
    }

    /** Back to default settings: the backup folder and the schedule. Backups are not touched. */
    fun resetSettings(context: Context) {
        File(context.filesDir, SETTINGS_FILE).delete()
    }

    private fun report(thread: Thread, e: Throwable): String {
        val text = buildString {
            appendLine("Stowbox ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Time: ${DateFormat.getDateTimeInstance().format(Date())}")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(e.stackTraceToString())
        }
        val hidden = runCatching { secrets() }.getOrDefault(emptyList()).filter { it.length >= 8 }
        return hidden.fold(text) { acc, s -> acc.replace(s, "<hidden>") }
    }
}
