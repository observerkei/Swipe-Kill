package com.observerkei.swipekill.hook

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import com.observerkei.swipekill.config.HookSync
import com.observerkei.swipekill.util.Logger

/**
 * Receives "sync" requests from the APK inside system_server.
 * Only the APK (signature permission) can send them. On a request the hook pulls the applied
 * config into memory once and sends its kill counts back; the APK is alive at that moment.
 */
object ConfigSync {

    @Volatile
    private var registered = false

    /** Called from hooks; registers once system_server has a Context (retried until it works). */
    fun ensureRegistered() {
        if (registered) return
        synchronized(this) {
            if (registered) return
            try {
                val at = Class.forName("android.app.ActivityThread")
                val app = at.getMethod("currentApplication").invoke(null) as? Context ?: return
                val thread = HandlerThread("SwipeKillSync").also { it.start() }
                val handler = Handler(thread.looper)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        Logger.info("ConfigSync", "Sync requested by APK")
                        HookConfigCache.refresh()
                        pushCountsToApp()
                    }
                }
                val filter = IntentFilter(HookSync.ACTION)
                if (Build.VERSION.SDK_INT >= 33) {
                    app.registerReceiver(
                        receiver, filter, HookSync.PERMISSION, handler, Context.RECEIVER_EXPORTED
                    )
                } else {
                    app.registerReceiver(receiver, filter, HookSync.PERMISSION, handler)
                }
                registered = true
                Logger.info("ConfigSync", "Sync receiver registered")
            } catch (t: Throwable) {
                Logger.debug("ConfigSync", "Register failed: ${t.message}")
            }
        }
    }

    /** Hook memory is the source of truth for kill counts; mirror them into the running APK. */
    private fun pushCountsToApp() {
        val loader = ConfigSync::class.java.classLoader ?: return
        HookRuntimeState.getAllKillCounts().forEach { (pkg, count) ->
            HookInstaller.notifyAppKillCount(pkg, count, loader)
        }
    }
}
