// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.stowbox.MainActivity
import com.stowbox.Notifications
import com.stowbox.R
import com.stowbox.data.InstalledApps
import com.stowbox.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

object ScheduledBackup {
    private const val NAME = "weekly-backup"
    const val EXTRA_PICK_FOLDER = "pick_folder"

    /** [days] between runs; a changed interval replaces the planned run. */
    fun apply(context: Context, on: Boolean, days: Int) {
        val wm = WorkManager.getInstance(context)
        if (!on) {
            wm.cancelUniqueWork(NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<ScheduledBackupWorker>(days.toLong(), TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** When WorkManager plans the next run, or null if none is planned. */
    fun nextRun(context: Context): Flow<Long?> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NAME).map { infos ->
            infos.firstOrNull { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
                ?.nextScheduleTimeMillis?.takeIf { it != Long.MAX_VALUE }
        }
}

class ScheduledBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val settings = Settings(applicationContext)
        val folder = settings.folder()
        if (folder == null || !settings.hasPermission(folder)) {
            finish(settings, "Scheduled backup didn't run", "No access to the backup folder. Tap to pick it again.", pickFolder = true)
            return Result.failure()
        }
        setForeground(foregroundInfo("Starting"))
        val apps = withContext(Dispatchers.IO) { InstalledApps.list(applicationContext) }
        val state = coroutineScope {
            val updates = launch {
                BackupJobs.state.collect { s ->
                    val p = s?.progress ?: return@collect
                    setForeground(foregroundInfo("${p.appIndex + 1} of ${p.appCount}: ${p.label}", (p.totalFraction * 100).toInt()))
                }
            }
            withContext(Dispatchers.IO) { BackupJobs.runNow(applicationContext, apps, changedOnly = true) }.also { updates.cancel() }
        }
        if (state == null) {
            // A backup started by hand is running; it covers this week.
            finish(settings, "Scheduled backup skipped", "Another backup was running")
            return Result.success()
        }
        val text = state.error ?: BackupService.summary(state)
        finish(settings, "Scheduled backup finished", text)
        return if (state.error != null) Result.failure() else Result.success()
    }

    private suspend fun finish(settings: Settings, title: String, text: String, pickFolder: Boolean = false) {
        settings.setLastScheduledRun("${DateFormat.getDateTimeInstance().format(Date())}: $text")
        if (!Notifications.allowed(applicationContext)) return
        val intent = Intent(applicationContext, MainActivity::class.java).putExtra(ScheduledBackup.EXTRA_PICK_FOLDER, pickFolder)
        val open = PendingIntent.getActivity(applicationContext, 2, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(applicationContext, Notifications.CHANNEL_RESULTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(applicationContext).notify(Notifications.SCHEDULE_RESULT_ID, n)
    }

    private fun foregroundInfo(text: String, percent: Int = 0): ForegroundInfo {
        val n = NotificationCompat.Builder(applicationContext, Notifications.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Scheduled backup")
            .setContentText(text)
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Cancel", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(Notifications.SCHEDULE_PROGRESS_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(Notifications.SCHEDULE_PROGRESS_ID, n)
        }
    }
}
