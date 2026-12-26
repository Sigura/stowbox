// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

/** What a running backup, restore or download shows: the current app and the whole job. */
data class JobProgress(
    val appIndex: Int,
    val appCount: Int,
    val label: String,
    val fileIndex: Int,
    val fileCount: Int,
    val appDone: Long,
    val appTotal: Long,
    val totalDone: Long,
    val total: Long,
) {
    val appFraction: Float get() = fraction(appDone, appTotal)
    val totalFraction: Float get() = fraction(totalDone, total)

    private fun fraction(done: Long, of: Long) = if (of <= 0) 0f else (done.toDouble() / of).toFloat().coerceIn(0f, 1f)
}

sealed interface Outcome {
    data class Done(val files: Int, val bytes: Long) : Outcome
    data class Skipped(val reason: String) : Outcome
    data class Failed(val message: String) : Outcome
    data object Cancelled : Outcome
}

data class AppResult(val packageName: String, val label: String, val versionCode: Long, val outcome: Outcome)

/**
 * Adds up progress over the apps of a job. [sizes] are the expected sizes of each app, in job
 * order; an app that is skipped or fails leaves the total, so the bar still ends at 100 %.
 */
class ProgressTracker(private val labels: List<String>, sizes: List<Long>) {
    init {
        require(labels.size == sizes.size)
    }

    private val expected = sizes.toLongArray()
    private var finishedBytes = 0L
    private var app = -1
    private var fileIndex = 0
    private var fileCount = 0
    private var appDone = 0L
    private var appTotal = 0L
    private var inApp = false

    val appCount: Int get() = labels.size

    fun startApp(index: Int, fileCount: Int, appTotal: Long): JobProgress {
        app = index
        inApp = true
        fileIndex = 0
        this.fileCount = fileCount
        appDone = 0
        this.appTotal = appTotal
        expected[index] = appTotal
        return snapshot()
    }

    fun startFile(index: Int): JobProgress {
        fileIndex = index
        return snapshot()
    }

    fun bytes(appDone: Long): JobProgress {
        this.appDone = appDone
        return snapshot()
    }

    /** The app is over: [countedBytes] is what it really added (0 if skipped or failed). */
    fun finishApp(countedBytes: Long): JobProgress {
        expected[app] = countedBytes
        finishedBytes += countedBytes
        inApp = false
        appDone = appTotal
        fileIndex = fileCount
        return snapshot()
    }

    fun snapshot(): JobProgress {
        val running = if (inApp) appDone else 0L
        return JobProgress(
            appIndex = app.coerceAtLeast(0),
            appCount = labels.size,
            label = labels.getOrElse(app) { "" },
            fileIndex = fileIndex,
            fileCount = fileCount,
            appDone = appDone,
            appTotal = appTotal,
            totalDone = finishedBytes + running,
            total = expected.sum(),
        )
    }
}
