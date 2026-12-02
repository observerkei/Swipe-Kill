package com.observerkei.swipekill.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import com.observerkei.swipekill.core.KillStatsStore
import com.observerkei.swipekill.core.SystemAppGuard
import com.observerkei.swipekill.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads user applications only. System apps are never listed in the UI
 * and are always treated as protected by KillPolicy.
 */
class AppRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager

    suspend fun loadInstalledApplications(
        manualPackages: Set<String>
    ): List<com.observerkei.swipekill.data.AppInfo> = withContext(Dispatchers.IO) {
        KillStatsStore.attach(context)
        val result = mutableListOf<com.observerkei.swipekill.data.AppInfo>()
        val seen = mutableSetOf<String>()

        try {
            val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            for (info in packages) {
                if (SystemAppGuard.isSystemApplication(info)) {
                    continue
                }
                val pkg = info.packageName
                seen.add(pkg)
                result.add(
                    _root_ide_package_.com.observerkei.swipekill.data.AppInfo(
                        packageName = pkg,
                        applicationName = resolveApplicationLabel(info),
                        icon = resolveApplicationIcon(info),
                        isSystemApplication = false,
                        isInstalled = true,
                        isManuallyAdded = pkg in manualPackages,
                        killCount = KillStatsStore.getCount(pkg)
                    )
                )
            }
        } catch (e: Exception) {
            Logger.error("AppRepository", "Failed to load installed applications", e)
        }

        for (pkg in manualPackages) {
            if (pkg !in seen) {
                if (SystemAppGuard.isSystemApplication(context, pkg)) {
                    continue
                }
                result.add(
                    _root_ide_package_.com.observerkei.swipekill.data.AppInfo(
                        packageName = pkg,
                        applicationName = pkg,
                        icon = getDefaultIcon(),
                        isSystemApplication = false,
                        isInstalled = false,
                        isManuallyAdded = true,
                        killCount = KillStatsStore.getCount(pkg)
                    )
                )
            }
        }
        result
    }

    suspend fun refreshApplications(manualPackages: Set<String>): List<com.observerkei.swipekill.data.AppInfo> {
        return loadInstalledApplications(manualPackages)
    }

    fun resolveApplicationLabel(info: ApplicationInfo): String {
        return try {
            pm.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            info.packageName
        }
    }

    fun resolveApplicationIcon(info: ApplicationInfo): Drawable? {
        return try {
            // Launcher-style lookup first (activity icon), so icon packs that map
            // components can replace it; fall back to the application icon.
            val component = pm.getLaunchIntentForPackage(info.packageName)?.component
            if (component != null) pm.getActivityIcon(component) else pm.getApplicationIcon(info)
        } catch (_: Exception) {
            try {
                pm.getApplicationIcon(info)
            } catch (_: Exception) {
                getDefaultIcon()
            }
        }
    }

    private fun getDefaultIcon(): Drawable? {
        return try {
            pm.defaultActivityIcon
        } catch (_: Exception) {
            null
        }
    }
}
