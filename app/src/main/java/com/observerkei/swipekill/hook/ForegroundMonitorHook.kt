package com.observerkei.swipekill.hook

import android.content.Intent
import io.github.libxposed.api.XposedInterface
import com.observerkei.swipekill.core.KillScheduler
import com.observerkei.swipekill.util.Logger

/**
 * Cancels a pending kill when the target package is opened again.
 * Every activity start goes through ATMS (startActivity*), so the package of the started
 * Intent is the app being opened: its pending kill is dropped before the start proceeds.
 */
object ForegroundMonitorHook {

    private val CLASSES = arrayOf(
        "com.android.server.wm.ActivityTaskManagerService",
        // Internal callers: PendingIntent (notifications), LauncherApps, ...
        "com.android.server.wm.ActivityTaskManagerService\$LocalService"
    )

    @Volatile
    private var schedulerRef: KillScheduler? = null

    fun install(module: XposedInterface, classLoader: ClassLoader, scheduler: KillScheduler) {
        schedulerRef = scheduler
        for (className in CLASSES) {
            try {
                val clazz = Class.forName(className, false, classLoader)
                val methods = clazz.declaredMethods.filter { it.name.startsWith("startActivit") }
                for (method in methods) {
                    try {
                        module.hook(method).intercept(object : XposedInterface.Hooker {
                            override fun intercept(chain: XposedInterface.Chain): Any? {
                                ConfigSync.ensureRegistered()
                                for (arg in chain.args) {
                                    cancelForStarted(arg)
                                }
                                return chain.proceed()
                            }
                        })
                        Logger.info("ForegroundMonitor", "Hooked ${method.declaringClass.name}.${method.name}")
                    } catch (t: Throwable) {
                        Logger.debug("ForegroundMonitor", "Skip method ${method.name}: ${t.message}")
                    }
                }
            } catch (t: Throwable) {
                Logger.warn("ForegroundMonitor", "Not installed for $className: ${t.message}")
            }
        }
    }

    private fun cancelForStarted(arg: Any?) {
        val intents = when (arg) {
            is Intent -> listOf(arg)
            is Array<*> -> arg.filterIsInstance<Intent>()
            else -> return
        }
        for (intent in intents) {
            val pkg = intent.component?.packageName ?: intent.`package`
            if (!pkg.isNullOrBlank()) {
                schedulerRef?.cancelForPackage(pkg)
            }
        }
    }
}
