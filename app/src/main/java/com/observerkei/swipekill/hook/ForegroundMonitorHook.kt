package com.observerkei.swipekill.hook

import io.github.libxposed.api.XposedInterface
import com.observerkei.swipekill.core.KillScheduler
import com.observerkei.swipekill.util.Logger

/**
 * Cancels a pending kill when the target package returns to the foreground.
 */
object ForegroundMonitorHook {

    @Volatile
    private var schedulerRef: KillScheduler? = null

    fun install(module: XposedInterface, classLoader: ClassLoader, scheduler: KillScheduler) {
        schedulerRef = scheduler
        try {
            val clazz = Class.forName(
                "com.android.server.wm.ActivityTaskManagerService",
                false,
                classLoader
            )
            // setResumedActivityUncheckLocked / setFocusedTask vary by version — hook broadly
            val methods = clazz.declaredMethods.filter {
                it.name.contains("setResumed", ignoreCase = true) ||
                    it.name == "setFocusedTask" ||
                    it.name.contains("resumeTop", ignoreCase = true)
            }
            for (method in methods) {
                try {
                    module.hook(method).intercept(object : XposedInterface.Hooker {
                        override fun intercept(chain: XposedInterface.Chain): Any? {
                            val result = chain.proceed()
                            for (arg in chain.args) {
                                if (arg == null) continue
                                val pkg = readPackage(arg)
                                if (!pkg.isNullOrBlank()) {
                                    schedulerRef?.cancelForPackage(pkg)
                                }
                            }
                            return result
                        }
                    })
                    Logger.info("ForegroundMonitor", "Hooked ${method.declaringClass.name}.${method.name}")
                } catch (t: Throwable) {
                    Logger.debug("ForegroundMonitor", "Skip method ${method.name}: ${t.message}")
                }
            }
        } catch (t: Throwable) {
            Logger.warn("ForegroundMonitor", "Foreground monitor not fully installed", t)
        }
    }

    private fun readPackage(obj: Any): String? {
        return try {
            val m = obj.javaClass.methods.firstOrNull {
                (it.name == "getPackageName" || it.name == "getBasePackageName") &&
                    it.parameterTypes.isEmpty()
            }
            m?.invoke(obj) as? String
        } catch (_: Throwable) {
            null
        }
    }
}
