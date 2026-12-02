package com.observerkei.swipekill.hook

import io.github.libxposed.api.XposedInterface
import com.observerkei.swipekill.core.KillScheduler
import com.observerkei.swipekill.util.Logger

/**
 * Primary hook: ActivityTaskManagerService.removeTask(int taskId, ...)
 * Package is resolved from taskId via ATMS / Task reflection.
 */
object GenericSwipeHook {

    @Volatile
    private var schedulerRef: KillScheduler? = null

    @Volatile
    private var atmsInstance: Any? = null

    @Volatile
    private var classLoaderRef: ClassLoader? = null

    fun install(module: XposedInterface, classLoader: ClassLoader, scheduler: KillScheduler) {
        schedulerRef = scheduler
        classLoaderRef = classLoader

        hookClearAll(module, classLoader)

        val primary = "com.android.server.wm.ActivityTaskManagerService" to "removeTask"
        val fallback = "com.android.server.am.ActivityManagerService" to "removeTask"

        val primaryCount = hookClassMethod(module, classLoader, primary.first, primary.second)
        if (primaryCount > 0) {
            Logger.info(
                "GenericSwipeHook",
                "Using primary hook: ${primary.first}.${primary.second} ($primaryCount overload(s))"
            )
            return
        }

        Logger.warn("GenericSwipeHook", "Primary ATMS missing, trying AMS.removeTask")
        val fallbackCount = hookClassMethod(module, classLoader, fallback.first, fallback.second)
        if (fallbackCount == 0) {
            Logger.error("GenericSwipeHook", "No removeTask hook installed")
        } else {
            Logger.info(
                "GenericSwipeHook",
                "Using fallback: ${fallback.first}.${fallback.second} ($fallbackCount)"
            )
        }
    }

    /**
     * "Clear all" in Recents: ATMS.removeAllVisibleRecentTasks().
     * It does not go through removeTask, so every open card is read first and, once all of
     * them are gone, each package is handed to the same kill logic as a last-card swipe.
     */
    private fun hookClearAll(module: XposedInterface, classLoader: ClassLoader) {
        val className = "com.android.server.wm.ActivityTaskManagerService"
        val methodName = "removeAllVisibleRecentTasks"
        try {
            val clazz = Class.forName(className, false, classLoader)
            val matched = clazz.declaredMethods.filter { it.name == methodName }
            for (method in matched) {
                try {
                    module.hook(method).intercept(object : XposedInterface.Hooker {
                        override fun intercept(chain: XposedInterface.Chain): Any? {
                            ConfigSync.ensureRegistered()
                            // Read all open cards BEFORE they are destroyed
                            val cards = _root_ide_package_.com.observerkei.swipekill.hook.OpenCards.query(chain.thisObject)
                            val result = chain.proceed()
                            try {
                                onAllTasksRemoved(cards)
                            } catch (t: Throwable) {
                                Logger.error("GenericSwipeHook", "Clear all handler error", t)
                            }
                            return result
                        }
                    })
                    Logger.info("GenericSwipeHook", "Hooked $className.$methodName")
                } catch (t: Throwable) {
                    Logger.warn("GenericSwipeHook", "Failed $className.$methodName: ${t.message}")
                }
            }
            if (matched.isEmpty()) {
                Logger.warn("GenericSwipeHook", "$className.$methodName not found")
            }
        } catch (t: Throwable) {
            Logger.warn("GenericSwipeHook", "Clear all hook not installed: ${t.message}")
        }
    }

    private fun onAllTasksRemoved(cards: Map<Int, String>?) {
        if (cards.isNullOrEmpty()) {
            Logger.warn("GenericSwipeHook", "Clear all: open cards unresolved (skip kill)")
            return
        }
        val homes = _root_ide_package_.com.observerkei.swipekill.hook.OpenCards.homePackages()
        for (pkg in cards.values.toSet()) {
            if (pkg == "android" || pkg == "com.android.systemui" ||
                pkg in homes
            ) {
                Logger.info("GenericSwipeHook", "Clear all: skip system package=$pkg")
                continue
            }
            Logger.info("GenericSwipeHook", "Clear all: package=$pkg")
            schedulerRef?.schedule(
                packageName = pkg,
                uid = -1,
                userId = 0,
                pid = -1,
                originalMethod = null,
                originalThisObject = null,
                originalArguments = null
            )
        }
    }

    private fun hookClassMethod(
        module: XposedInterface,
        classLoader: ClassLoader,
        className: String,
        methodName: String
    ): Int {
        return try {
            val clazz = Class.forName(className, false, classLoader)
            val matched = clazz.declaredMethods.filter { it.name == methodName }
            var count = 0
            for (method in matched) {
                try {
                    module.hook(method).intercept(object : XposedInterface.Hooker {
                        override fun intercept(chain: XposedInterface.Chain): Any? {
                            // Capture ATMS/AMS "this" before proceed
                            val thisObj = chain.thisObject
                            if (thisObj != null && atmsInstance == null) {
                                atmsInstance = thisObj
                            }
                            val args = chain.args.toTypedArray()
                            ConfigSync.ensureRegistered()
                            // Read all open cards BEFORE removeTask destroys the task
                            val taskId = args.firstOrNull { it is Int && (it as Int) > 0 } as? Int
                            val cards = _root_ide_package_.com.observerkei.swipekill.hook.OpenCards.query(thisObj)
                            val pkgBefore = taskId?.let { cards?.get(it) }
                            val result = chain.proceed()
                            try {
                                onTaskRemoved(className, methodName, args, thisObj, pkgBefore, cards)
                            } catch (t: Throwable) {
                                Logger.error("GenericSwipeHook", "Handler error", t)
                            }
                            return result
                        }
                    })
                    count++
                    Logger.info(
                        "GenericSwipeHook",
                        "Hooked $className.$methodName params=${method.parameterTypes.contentToString()}"
                    )
                } catch (t: Throwable) {
                    Logger.warn("GenericSwipeHook", "Failed $className.$methodName: ${t.message}")
                }
            }
            count
        } catch (_: ClassNotFoundException) {
            Logger.info("GenericSwipeHook", "Class not present: $className")
            0
        } catch (t: Throwable) {
            Logger.warn("GenericSwipeHook", "hookClassMethod error: ${t.message}")
            0
        }
    }

    private fun onTaskRemoved(
        className: String,
        methodName: String,
        args: Array<Any?>,
        thisObj: Any?,
        pkgBefore: String?,
        cards: Map<Int, String>?
    ) {
        val pkg = pkgBefore
        if (pkg.isNullOrBlank()) {
            val taskId = args.firstOrNull { it is Int } as? Int
            Logger.warn(
                "GenericSwipeHook",
                "$methodName taskId=$taskId package still unresolved (skip kill)"
            )
            return
        }
        // Same package may own several cards: only the last swiped card reaches the kill logic
        val removedTaskId = args.firstOrNull { it is Int && (it as Int) > 0 } as? Int
        if (cards != null && cards.any { it.key != removedTaskId && it.value == pkg }) {
            Logger.info(
                "GenericSwipeHook",
                "Skip kill: package=$pkg still has other cards (taskId=$removedTaskId)"
            )
            return
        }
        if (pkg == "android" || pkg == "com.android.systemui") {
            Logger.info("GenericSwipeHook", "Skip system package=$pkg")
            return
        }
        Logger.info(
            "GenericSwipeHook",
            "Swipe removeTask: package=$pkg via $className.$methodName"
        )
        schedulerRef?.schedule(
            packageName = pkg,
            uid = -1,
            userId = 0,
            pid = -1,
            originalMethod = null,
            originalThisObject = null,
            originalArguments = null
        )
    }

    private fun resolvePackage(args: Array<Any?>, serviceThis: Any?): String? {
        // 1) Direct package in args
        for (arg in args) {
            if (arg == null) continue
            if (arg is String && arg.matches(Regex("[a-zA-Z][\\w]*(\\.[a-zA-Z][\\w]*)+"))) {
                return arg
            }
            readPackageFromObject(arg)?.let { return it }
        }
        // 2) taskId -> Task -> package
        val taskId = args.firstOrNull { it is Int && (it as Int) > 0 } as? Int
        if (taskId != null) {
            val fromTask = resolvePackageFromTaskId(taskId, serviceThis)
            if (!fromTask.isNullOrBlank()) return fromTask
        }
        return null
    }

    private fun resolvePackageFromTaskId(taskId: Int, serviceThis: Any?): String? {
        val service = serviceThis ?: atmsInstance
        if (service == null) {
            Logger.info("GenericSwipeHook", "No ATMS instance to resolve taskId=$taskId")
            return null
        }
        val cl = classLoaderRef

        // Try a series of known helpers on ATMS / RootWindowContainer
        val task = findTaskObject(service, taskId, cl) ?: return null
        val pkg = readPackageFromObject(task)
        if (!pkg.isNullOrBlank()) {
            Logger.info("GenericSwipeHook", "Resolved taskId=$taskId -> package=$pkg")
            return pkg
        }
        Logger.info("GenericSwipeHook", "Task object found for taskId=$taskId but no package field")
        return null
    }

    private fun findTaskObject(service: Any, taskId: Int, cl: ClassLoader?): Any? {
        val methodNames = arrayOf(
            "anyTaskForId",
            "getAnyTaskForId",
            "getTask",
            "getRootTask",
            "getTopTask"
        )
        // Direct methods on ATMS
        for (name in methodNames) {
            invokeTaskLookup(service, name, taskId)?.let { return it }
        }
        // mRootWindowContainer / mWindowManager fields
        for (fieldName in arrayOf(
            "mRootWindowContainer", "mRoot", "mWindowManager", "mAtmLock"
        )) {
            try {
                val f = findField(service.javaClass, fieldName) ?: continue
                f.isAccessible = true
                val container = f.get(service) ?: continue
                for (name in methodNames) {
                    invokeTaskLookup(container, name, taskId)?.let { return it }
                }
                // RootWindowContainer.getRootTask(int) / anyTaskForId(int, int)
                invokeTaskLookup(container, "getRootTask", taskId)?.let { return it }
            } catch (t: Throwable) {
                Logger.debug("GenericSwipeHook", "field $fieldName: ${t.message}")
            }
        }

        // RecentTasks
        try {
            val f = findField(service.javaClass, "mRecentTasks")
                ?: findField(service.javaClass, "mTaskSupervisor")?.let { sup ->
                    sup.isAccessible = true
                    val supervisor = sup.get(service)
                    if (supervisor != null) findField(supervisor.javaClass, "mRecentTasks")
                    else null
                }
            if (f != null) {
                f.isAccessible = true
                var recent = f.get(service)
                if (recent == null) {
                    // if field was on supervisor path
                }
                // Try on AMS companion
            }
        } catch (_: Throwable) {
        }

        // ActivityManagerService.getRecentTasks filter by id via reflection — heavy, skip

        // getTasks / getAllRootTaskInfos style on IActivityTaskManager
        try {
            for (m in service.javaClass.declaredMethods) {
                if (m.name != "anyTaskForId" && m.name != "getAnyTaskForId") continue
                m.isAccessible = true
                val params = m.parameterTypes
                val result = when {
                    params.size == 1 && params[0] == Int::class.javaPrimitiveType ->
                        m.invoke(service, taskId)
                    params.size == 2 &&
                        params[0] == Int::class.javaPrimitiveType &&
                        params[1] == Int::class.javaPrimitiveType ->
                        // anyTaskForId(int id, int matchMode)
                        m.invoke(service, taskId, 2 /* MATCH_ATTACHED_TASK_OR_RECENT_TASKS approx */)
                    params.size == 3 ->
                        m.invoke(service, taskId, 2, 0)
                    else -> null
                }
                if (result != null) return result
            }
        } catch (t: Throwable) {
            Logger.debug("GenericSwipeHook", "anyTaskForId scan: ${t.message}")
        }

        Logger.info("GenericSwipeHook", "findTaskObject failed for taskId=$taskId")
        return null
    }

    private fun invokeTaskLookup(target: Any, methodName: String, taskId: Int): Any? {
        try {
            for (m in target.javaClass.methods) {
                if (m.name != methodName) continue
                m.isAccessible = true
                val params = m.parameterTypes
                try {
                    when {
                        params.size == 1 && isInt(params[0]) -> {
                            val r = m.invoke(target, taskId)
                            if (r != null) return r
                        }
                        params.size == 2 && isInt(params[0]) && isInt(params[1]) -> {
                            // matchMode: try 0 and 2
                            for (mode in intArrayOf(2, 0, 1)) {
                                val r = m.invoke(target, taskId, mode)
                                if (r != null) return r
                            }
                        }
                        params.size == 3 && isInt(params[0]) -> {
                            val r = m.invoke(target, taskId, 2, false)
                            if (r != null) return r
                        }
                    }
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    private fun isInt(c: Class<*>): Boolean =
        c == Int::class.javaPrimitiveType || c == Integer::class.java

    private fun findField(clazz: Class<*>, name: String): java.lang.reflect.Field? {
        var c: Class<*>? = clazz
        while (c != null) {
            try {
                return c.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        return null
    }

    internal fun readPackageFromObject(obj: Any): String? {
        for (name in arrayOf(
            "getBasePackageName", "getPackageName", "getCallingPackage",
            "getRootPackageName"
        )) {
            try {
                val m = obj.javaClass.methods.firstOrNull {
                    it.name == name && it.parameterTypes.isEmpty()
                } ?: continue
                val v = m.invoke(obj) as? String
                if (!v.isNullOrBlank() && v.contains('.')) return v
            } catch (_: Throwable) {
            }
        }
        // Task.realActivity / intent
        for (name in arrayOf("realActivity", "mRealActivity", "origActivity", "topActivity")) {
            try {
                val f = findField(obj.javaClass, name) ?: continue
                f.isAccessible = true
                val cn = f.get(obj) ?: continue
                val pkg = when (cn) {
                    is String -> cn
                    else -> cn.javaClass.methods.firstOrNull {
                        it.name == "getPackageName" && it.parameterTypes.isEmpty()
                    }?.invoke(cn) as? String
                }
                if (!pkg.isNullOrBlank() && pkg.contains('.')) return pkg
            } catch (_: Throwable) {
            }
        }
        try {
            for (f in obj.javaClass.declaredFields) {
                if (f.name.contains("package", true) || f.name == "affinity") {
                    f.isAccessible = true
                    val v = f.get(obj) as? String
                    if (!v.isNullOrBlank() && v.contains('.')) return v
                }
            }
        } catch (_: Throwable) {
        }
        // Nested Task.mCallingPackage
        try {
            val f = findField(obj.javaClass, "mCallingPackage")
            if (f != null) {
                f.isAccessible = true
                val v = f.get(obj) as? String
                if (!v.isNullOrBlank()) return v
            }
        } catch (_: Throwable) {
        }
        return null
    }
}
