package com.observerkei.swipekill.hook

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import io.github.libxposed.api.XposedInterface
import com.observerkei.swipekill.core.KillScheduler
import com.observerkei.swipekill.core.RootKillExecutor
import com.observerkei.swipekill.core.SystemAppGuard
import com.observerkei.swipekill.util.Logger

object HookInstaller {

    @Volatile
    private var installed = false

    private const val OWN_PACKAGE = "com.observerkei.swipekill"

    private val STATS_URI: Uri =
        Uri.parse("content://com.observerkei.swipekill.stats/kill")

    fun install(module: XposedInterface, classLoader: ClassLoader) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            try {
                HookConfigCache.loadSaved()
                val scheduler = createScheduler(classLoader)
                GenericSwipeHook.install(module, classLoader, scheduler)
                ForegroundMonitorHook.install(module, classLoader, scheduler)
                installed = true
                Logger.info(
                    "HookInstaller",
                    "Installed removeTask hooks; kill state is in-memory on hook side"
                )
            } catch (t: Throwable) {
                Logger.error("HookInstaller", "Hook installation failed", t)
            }
        }
    }

    private fun createScheduler(classLoader: ClassLoader): KillScheduler {
        return KillScheduler(
            configProvider = { HookConfigCache.get() },
            killExecutor = { task ->
                if (SystemAppGuard.isSystemApplicationInSystemServer(task.packageName, classLoader)) {
                    Logger.info("KillExecutor", "Abort system app: ${task.packageName}")
                    return@KillScheduler
                }
                // The delay is over: a new card means the app was opened again meanwhile
                if (OpenCards.isOpen(task.packageName)) {
                    Logger.info("KillExecutor", "Abort re-entered app: ${task.packageName}")
                    return@KillScheduler
                }
                val ok = RootKillExecutor.kill(task.packageName, task.pid, task.userId)
                if (ok) {
                    val count = HookRuntimeState.incrementKillCount(task.packageName)
                    // Notifying our own provider would start the process we just killed
                    if (task.packageName != OWN_PACKAGE) {
                        notifyAppKillCount(task.packageName, count, classLoader)
                    }
                }
            }
        )
    }

    /** Best-effort UI update; hook does not depend on success. */
    internal fun notifyAppKillCount(packageName: String, count: Int, classLoader: ClassLoader) {
        try {
            val at = Class.forName("android.app.ActivityThread", false, classLoader)
            val app = at.getMethod("currentApplication").invoke(null) as? Context ?: return
            val values = ContentValues().apply {
                put("package", packageName)
                put("count", count)
            }
            val uri = app.contentResolver.insert(STATS_URI, values)
            Logger.info("HookInstaller", "Notified app kill count package=$packageName count=$count uri=$uri")
        } catch (t: Throwable) {
            Logger.debug("HookInstaller", "UI notify skipped: ${t.message}")
        }
    }
}
