package com.observerkei.swipekill

import android.app.Application
import com.observerkei.swipekill.config.ConfigStore
import com.observerkei.swipekill.config.HookSync
import com.observerkei.swipekill.util.Logger
import com.observerkei.swipekill.util.ThemeHelper

class SwipeKillApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // Restore the logging switch before anything else logs
        Logger.enabled = ConfigStore(this).read().loggingEnabled

        // Apply saved theme as early as possible
        ThemeHelper.applySaved(this)

        // Hook keeps its config in memory: let it pull the applied config once at app start
        HookSync.request(this)
    }
}
