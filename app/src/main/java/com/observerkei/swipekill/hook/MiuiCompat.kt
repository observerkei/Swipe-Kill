package com.observerkei.swipekill.hook

import com.observerkei.swipekill.util.Logger
import java.lang.reflect.Method

/**
 * MIUI / HyperOS compatibility helpers.
 * Detects presence of ProcessSceneCleaner and validates method signatures via reflection.
 * Never assumes a private signature is verified until checked against the running system.
 */
object MiuiCompat {

    private const val PROCESS_SCENE_CLEANER = "com.android.server.am.ProcessSceneCleaner"
    // Alternative packages seen on some HyperOS builds
    private val CANDIDATE_CLASSES = listOf(
        "com.android.server.am.ProcessSceneCleaner",
        "com.miui.server.process.ProcessSceneCleaner"
    )

    fun detectMiuiOrHyperOS(): Boolean {
        return try {
            Class.forName("miui.os.Build") != null ||
                System.getProperty("ro.miui.ui.version.name") != null ||
                System.getProperty("ro.hyper.os.version") != null
        } catch (_: Throwable) {
            false
        }
    }

    fun resolveProcessSceneCleaner(classLoader: ClassLoader): Class<*>? {
        for (name in CANDIDATE_CLASSES) {
            try {
                val clazz = Class.forName(name, false, classLoader)
                Logger.info("MiuiCompat", "Found ProcessSceneCleaner: $name")
                return clazz
            } catch (_: ClassNotFoundException) {
                // continue
            }
        }
        Logger.warn("MiuiCompat", "ProcessSceneCleaner not found on this ROM")
        return null
    }

    /**
     * Locate handleSwipeKill method. Signature may vary across versions.
     * Returns null if no compatible method is found.
     */
    fun resolveSwipeMethod(cleanerClass: Class<*>): Method? {
        val candidates = cleanerClass.declaredMethods.filter {
            it.name == "handleSwipeKill" || it.name.contains("SwipeKill", ignoreCase = true)
        }
        for (m in candidates) {
            if (validateMethodSignature(m)) {
                m.isAccessible = true
                Logger.info("MiuiCompat", "Resolved swipe method: ${m.name} params=${m.parameterTypes.contentToString()}")
                return m
            }
        }
        Logger.warn("MiuiCompat", "No compatible handleSwipeKill method found")
        return null
    }

    fun validateMethodSignature(method: Method): Boolean {
        // Accept methods that take at least one argument (ProcessConfig or similar)
        // Real validation would inspect parameter types against known MIUI classes.
        return method.parameterTypes.isNotEmpty()
    }

    fun reportHookCompatibility(success: Boolean, detail: String) {
        if (success) {
            Logger.info("MiuiCompat", "Hook compatibility OK: $detail")
        } else {
            Logger.warn("MiuiCompat", "Hook compatibility issue: $detail")
        }
    }
}
