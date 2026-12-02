package com.observerkei.swipekill.hook

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import com.observerkei.swipekill.util.Logger

/**
 * LSPosed API 102 entry point (generic Android, not MIUI-only).
 */
class HookEntry : XposedModule() {

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        Logger.info("HookEntry", "Module loaded in process=${param.processName}")
    }

    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        Logger.info("HookEntry", "onSystemServerStarting — install generic hooks (need System Framework scope)")
        try {
            HookInstaller.install(this, param.classLoader)
        } catch (t: Throwable) {
            Logger.error("HookEntry", "Failed to install hooks from onSystemServerStarting", t)
        }
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        when (param.packageName) {
            "android" -> {
                Logger.info("HookEntry", "onPackageLoaded: android")
                try {
                    HookInstaller.install(this, param.defaultClassLoader)
                } catch (t: Throwable) {
                    Logger.error("HookEntry", "Failed to install hooks from onPackageLoaded", t)
                }
            }
            "com.observerkei.swipekill" -> {
                installActivationHook(param.defaultClassLoader)
            }
        }
    }

    private fun installActivationHook(classLoader: ClassLoader) {
        try {
            val clazz = Class.forName(
                "com.observerkei.swipekill.util.ModuleStatus",
                false,
                classLoader
            )
            val method = clazz.getDeclaredMethod("isXposedActive")
            hook(method).intercept(object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any = true
            })
            Logger.info("HookEntry", "Activation hook installed")
        } catch (t: Throwable) {
            Logger.error("HookEntry", "Failed to install activation hook", t)
        }
    }
}
