package com.observerkei.swipekill.config

import android.content.Context
import android.content.Intent
import com.observerkei.swipekill.util.Logger

/**
 * APK -> hook: "pull my applied config now".
 * Sent by the first refresh when the screen opens, by every pull-to-refresh and after every Apply.
 * The hook never queries the APK on its own, so a stopped or killed APK is never started just
 * to read the config.
 */
object HookSync {

    const val ACTION = "com.observerkei.swipekill.action.SYNC_CONFIG"
    const val PERMISSION = "com.observerkei.swipekill.permission.ACCESS_CONFIG"

    fun request(context: Context) {
        try {
            context.sendBroadcast(Intent(ACTION))
            Logger.info("HookSync", "Sync requested")
        } catch (t: Throwable) {
            Logger.debug("HookSync", "Sync request failed: ${t.message}")
        }
    }
}
