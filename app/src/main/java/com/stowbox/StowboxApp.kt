// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox

import android.app.Application
import com.stowbox.crash.CrashHandler

class StowboxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The crash screen's process must not set up the app (or a handler of its own).
        if (CrashHandler.isCrashProcess(this)) return
        CrashHandler.install(this)
        Notifications.createChannels(this)
    }
}
