// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.ConcurrentHashMap

/** A status PackageInstaller sent for a session. */
data class InstallEvent(val sessionId: Int, val status: Int, val message: String?, val userAction: Intent?)

/** Hands PackageInstaller's results from [InstallReceiver] to the coroutine waiting on that session. */
object InstallEvents {
    private val channels = ConcurrentHashMap<Int, Channel<InstallEvent>>()

    fun open(sessionId: Int): Channel<InstallEvent> = Channel<InstallEvent>(Channel.UNLIMITED).also { channels[sessionId] = it }

    fun close(sessionId: Int) {
        channels.remove(sessionId)?.close()
    }

    fun deliver(event: InstallEvent) {
        channels[event.sessionId]?.trySend(event)
    }

    /** PackageInstaller's constant name for [status], shown with its message. */
    fun statusName(status: Int): String = when (status) {
        PackageInstaller.STATUS_SUCCESS -> "STATUS_SUCCESS"
        PackageInstaller.STATUS_PENDING_USER_ACTION -> "STATUS_PENDING_USER_ACTION"
        PackageInstaller.STATUS_FAILURE -> "STATUS_FAILURE"
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "STATUS_FAILURE_BLOCKED"
        PackageInstaller.STATUS_FAILURE_ABORTED -> "STATUS_FAILURE_ABORTED"
        PackageInstaller.STATUS_FAILURE_INVALID -> "STATUS_FAILURE_INVALID"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "STATUS_FAILURE_CONFLICT"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "STATUS_FAILURE_STORAGE"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "STATUS_FAILURE_INCOMPATIBLE"
        PackageInstaller.STATUS_FAILURE_TIMEOUT -> "STATUS_FAILURE_TIMEOUT"
        else -> "status $status"
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val action = if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            null
        }
        InstallEvents.deliver(InstallEvent(sessionId, status, message, action))
    }
}
