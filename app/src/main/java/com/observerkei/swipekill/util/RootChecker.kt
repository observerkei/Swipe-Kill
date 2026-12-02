package com.observerkei.swipekill.util

import java.io.File

/**
 * Lightweight root presence check for UI status only.
 * Does not request root privileges.
 */
object RootChecker {

    private val suPaths = arrayOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/vendor/bin/su",
        "/su/bin/su",
        "/data/local/xbin/su",
        "/data/local/bin/su"
    )

    fun isRootAvailable(): Boolean {
        // Binary presence
        if (suPaths.any { path ->
                val f = File(path)
                f.exists() && f.canExecute()
            }
        ) {
            return true
        }
        // Magisk marker (common on modern devices)
        if (File("/data/adb/magisk").exists() || File("/sbin/.magisk").exists()) {
            return true
        }
        // which su
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("which", "su"))
            val code = process.waitFor()
            code == 0 && process.inputStream.bufferedReader().readLine()?.isNotBlank() == true
        } catch (_: Exception) {
            false
        }
    }
}
