package com.observerkei.swipekill.hook

import io.github.libxposed.api.XposedInterface
import com.observerkei.swipekill.core.KillScheduler
import com.observerkei.swipekill.util.Logger

/**
 * MIUI / HyperOS swipe-to-kill entry (from project spec):
 *   ProcessSceneCleaner.handleSwipeKill(...)
 *
 * Do NOT hook generic removeTask — that fires when merely opening Recents.
 * System handles the card; we only schedule a delayed kill after a real swipe-kill.
 */
object SwipeHook {

    @Volatile
    private var schedulerRef: KillScheduler? = null

    fun install(
        module: XposedInterface,
        classLoader: ClassLoader,
        scheduler: KillScheduler
    ) {
        schedulerRef = scheduler

        val cleanerClass = MiuiCompat.resolveProcessSceneCleaner(classLoader)
        if (cleanerClass == null) {
            MiuiCompat.reportHookCompatibility(false, "ProcessSceneCleaner missing")
            Logger.error(
                "SwipeHook",
                "ProcessSceneCleaner not found — swipe kill hooks not installed"
            )
            return
        }

        var hooked = 0
        // Only handleSwipeKill (and close name variants), NOT removeTask / killAll by default
        val methods = cleanerClass.declaredMethods.filter { m ->
            m.name == "handleSwipeKill" ||
                (m.name.contains("SwipeKill", ignoreCase = true) &&
                    !m.name.contains("KillAll", ignoreCase = true))
        }

        if (methods.isEmpty()) {
            Logger.error("SwipeHook", "No handleSwipeKill method on ${cleanerClass.name}")
            MiuiCompat.reportHookCompatibility(false, "handleSwipeKill missing")
            return
        }

        for (method in methods) {
            try {
                method.isAccessible = true
                module.hook(method).intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        // Let system process the swipe card first (do not delay whole method)
                        val result = chain.proceed()
                        try {
                            val args = chain.args.toTypedArray()
                            val target = resolveSwipeTarget(args)
                            if (target != null) {
                                val (packageName, uid, pid) = target
                                Logger.info(
                                    "SwipeHook",
                                    "Swipe event detected: package=$packageName uid=$uid pid=$pid via ${method.name}"
                                )
                                schedulerRef?.schedule(
                                    packageName = packageName,
                                    uid = uid,
                                    userId = if (uid > 0) uid / 100000 else 0,
                                    pid = pid,
                                    originalMethod = chain.executable,
                                    originalThisObject = chain.thisObject,
                                    originalArguments = args
                                )
                            } else {
                                Logger.warn(
                                    "SwipeHook",
                                    "${method.name}: could not resolve package from ProcessConfig args"
                                )
                            }
                        } catch (t: Throwable) {
                            Logger.error("SwipeHook", "Error after handleSwipeKill", t)
                        }
                        return result
                    }
                })
                hooked++
                Logger.info(
                    "SwipeHook",
                    "Hooked ${cleanerClass.name}.${method.name} params=${method.parameterTypes.contentToString()}"
                )
            } catch (t: Throwable) {
                Logger.error("SwipeHook", "Failed to hook ${method.name}", t)
            }
        }

        MiuiCompat.reportHookCompatibility(hooked > 0, "handleSwipeKill x$hooked")
        Logger.info("SwipeHook", "Swipe hooks installed: $hooked")
    }

    /**
     * Resolve package / uid / pid from ProcessConfig (or similar) arguments.
     */
    private fun resolveSwipeTarget(args: Array<Any?>?): Triple<String, Int, Int>? {
        if (args.isNullOrEmpty()) return null
        for (arg in args) {
            if (arg == null) continue
            val pkg = readStringField(arg, arrayOf(
                "getPackageName", "getBasePackageName", "getProcessName",
                "mPackageName", "packageName", "processName"
            ))
            if (pkg.isNullOrBlank()) continue
            if (pkg == "android" || pkg == "com.observerkei.swipekill") continue

            val uid = readIntField(arg, arrayOf("getUid", "mUid", "uid", "getUserId"))
            val pid = readIntField(arg, arrayOf("getPid", "mPid", "pid"))
            return Triple(pkg, uid, pid)
        }
        // Sometimes package is a plain String argument
        for (arg in args) {
            if (arg is String && arg.matches(Regex("[a-zA-Z]\\w*(\\.[a-zA-Z]\\w*)+"))) {
                if (arg != "android" && arg != "com.observerkei.swipekill") {
                    return Triple(arg, -1, -1)
                }
            }
        }
        return null
    }

    private fun readStringField(obj: Any, names: Array<String>): String? {
        for (name in names) {
            try {
                val m = obj.javaClass.methods.firstOrNull {
                    it.name == name && it.parameterTypes.isEmpty()
                }
                if (m != null) {
                    val v = m.invoke(obj) as? String
                    if (!v.isNullOrBlank()) return v
                }
            } catch (_: Throwable) {
            }
            try {
                val f = obj.javaClass.declaredFields.firstOrNull { it.name == name }
                    ?: obj.javaClass.fields.firstOrNull { it.name == name }
                if (f != null) {
                    f.isAccessible = true
                    val v = f.get(obj) as? String
                    if (!v.isNullOrBlank()) return v
                }
            } catch (_: Throwable) {
            }
        }
        // Walk declared fields for nested package-like strings
        try {
            for (f in obj.javaClass.declaredFields) {
                f.isAccessible = true
                val v = f.get(obj) ?: continue
                if (v is String && v.matches(Regex("[a-zA-Z]\\w*(\\.[a-zA-Z]\\w*){1,}"))) {
                    return v
                }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    private fun readIntField(obj: Any, names: Array<String>): Int {
        for (name in names) {
            try {
                val m = obj.javaClass.methods.firstOrNull {
                    it.name == name && it.parameterTypes.isEmpty()
                }
                if (m != null) {
                    val v = m.invoke(obj)
                    if (v is Int) return v
                }
            } catch (_: Throwable) {
            }
            try {
                val f = obj.javaClass.declaredFields.firstOrNull { it.name == name }
                if (f != null) {
                    f.isAccessible = true
                    val v = f.get(obj)
                    if (v is Int) return v
                }
            } catch (_: Throwable) {
            }
        }
        return -1
    }
}
