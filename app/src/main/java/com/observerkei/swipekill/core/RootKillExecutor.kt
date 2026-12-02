package com.observerkei.swipekill.core

import android.os.Binder
import com.observerkei.swipekill.util.Logger
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit

/**
 * Kill / force-stop a package from system_server.
 *
 * Primary path: IActivityManager.forceStopPackage (no su required).
 * Fallback: shell `su -c am force-stop` only if su binary exists (usually NOT in system_server).
 */
object RootKillExecutor {

    fun kill(packageName: String, pid: Int = -1, userId: Int = 0): Boolean {
        if (packageName.isBlank()) return false
        Logger.info("RootKillExecutor", "Force-stop request: package=$packageName userId=$userId pid=$pid")

        // 1) Preferred: IActivityManager binder path — no root binary needed
        if (forceStopViaIActivityManager(packageName, userId)) {
            Logger.info("RootKillExecutor", "IActivityManager forceStopPackage OK: package=$packageName")
            return true
        }

        // 2) Optional su (rarely available inside system_server)
        if (isSuAvailable()) {
            if (runSu("am force-stop $packageName")) {
                Logger.info("RootKillExecutor", "su am force-stop OK: package=$packageName")
                return true
            }
            if (pid > 0 && runSu("kill -9 $pid")) {
                Logger.info("RootKillExecutor", "su kill -9 OK: pid=$pid")
                return true
            }
        } else {
            Logger.warn(
                "RootKillExecutor",
                "su not available in this process (expected in system_server); IActivityManager path failed"
            )
        }

        Logger.error("RootKillExecutor", "All force-stop paths failed: package=$packageName")
        return false
    }

    private fun forceStopViaIActivityManager(packageName: String, userId: Int): Boolean {
        return try {
            // android.app.ActivityManager.getService() -> IActivityManager
            val amClass = Class.forName("android.app.ActivityManager")
            var service: Any? = null
            for (name in arrayOf("getService", "getServiceNoCreate")) {
                try {
                    val m = amClass.getDeclaredMethod(name)
                    m.isAccessible = true
                    service = m.invoke(null)
                    if (service != null) break
                } catch (_: Throwable) {
                }
            }
            if (service == null) {
                // ActivityManagerNative.getDefault()
                try {
                    val native = Class.forName("android.app.ActivityManagerNative")
                    service = native.getMethod("getDefault").invoke(null)
                } catch (_: Throwable) {
                }
            }
            if (service == null) return false

            val methods = service.javaClass.methods.filter { it.name == "forceStopPackage" }
            for (m in methods) {
                try {
                    val params = m.parameterTypes
                    val identity = Binder.clearCallingIdentity()
                    try {
                        when {
                            params.size == 2 -> m.invoke(service, packageName, userId)
                            params.size == 1 -> m.invoke(service, packageName)
                            params.size >= 3 -> m.invoke(service, packageName, userId, "SwipeKill")
                            else -> continue
                        }
                    } finally {
                        Binder.restoreCallingIdentity(identity)
                    }
                    return true
                } catch (t: Throwable) {
                    Logger.warn("RootKillExecutor", "IActivityManager.forceStopPackage failed: ${t.message}")
                }
            }
            false
        } catch (t: Throwable) {
            Logger.warn("RootKillExecutor", "forceStopViaIActivityManager error: ${t.message}")
            false
        }
    }

    private fun runSu(command: String): Boolean {
        val su = findSuBinary() ?: return false
        return try {
            val process = Runtime.getRuntime().exec(arrayOf(su, "-c", command))
            val finished = process.waitFor(8, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return false
            }
            process.exitValue() == 0
        } catch (t: Throwable) {
            Logger.error("RootKillExecutor", "su exec failed: $command", t)
            false
        }
    }

    private fun findSuBinary(): String? {
        val paths = arrayOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su",
            "/vendor/bin/su", "/su/bin/su",
            "/data/local/xbin/su", "/data/local/bin/su"
        )
        return paths.firstOrNull { File(it).exists() }
    }

    fun isSuAvailable(): Boolean = findSuBinary() != null
}
