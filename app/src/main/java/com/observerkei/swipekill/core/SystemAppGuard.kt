package com.observerkei.swipekill.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.observerkei.swipekill.util.Logger

/**
 * System applications must never be killed. Always treated as protected.
 */
object SystemAppGuard {

    fun isSystemApplication(context: Context, packageName: String): Boolean {
        return try {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            isSystemApplication(info)
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (e: Exception) {
            Logger.warn("SystemAppGuard", "Failed to resolve system flag for $packageName", e)
            true
        }
    }

    fun isSystemApplication(info: ApplicationInfo): Boolean {
        val flags = info.flags
        return (flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
            (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }

    fun isSystemApplicationInSystemServer(packageName: String, classLoader: ClassLoader?): Boolean {
        if (packageName.isBlank()) return true
        if (packageName == "android" ||
            packageName == "com.android.systemui" ||
            packageName == "com.android.settings"
        ) {
            return true
        }
        return try {
            val activityThreadClass = Class.forName("android.app.ActivityThread", false, classLoader)
            val currentApp = activityThreadClass.getMethod("currentApplication").invoke(null)
            if (currentApp is Context) {
                return isSystemApplication(currentApp, packageName)
            }
            true
        } catch (e: Exception) {
            Logger.warn(
                "SystemAppGuard",
                "Cannot verify system app, skip kill: $packageName",
                e
            )
            true
        }
    }
}
