package com.observerkei.swipekill.hook

import android.content.Context
import android.content.Intent
import android.os.Binder
import com.observerkei.swipekill.util.Logger

/**
 * Reads the cards that are open right now (taskId -> package) straight from ATMS.
 * This is an active query made by the module itself at swipe time: it does not hook or
 * depend on whoever shows Recents, and it only lists running tasks that appear as cards
 * (not the "recent apps" history).
 */
object OpenCards {

    private const val MAX_TASKS = 100
    private const val INVALID_DISPLAY = -1

    @Volatile
    private var lastService: Any? = null

    /** True when [packageName] owns an open card right now (e.g. re-entered after its card was removed). */
    fun isOpen(packageName: String): Boolean =
        query(lastService)?.containsValue(packageName) == true

    /** Null when the list could not be read; callers then keep the original behavior. */
    fun query(service: Any?): Map<Int, String>? {
        if (service == null) return null
        lastService = service
        val token = Binder.clearCallingIdentity()
        try {
            val method = service.javaClass.methods
                .filter { it.name == "getTasks" && it.parameterTypes.all(::isSupported) }
                .filter { it.parameterTypes.isNotEmpty() && isInt(it.parameterTypes[0]) }
                .maxByOrNull { it.parameterTypes.size }
                ?: return null
            // getTasks(int maxNum, boolean filterOnlyVisibleRecents, boolean keepIntentExtra, int displayId)
            var firstInt = true
            var firstBoolean = true
            val args = method.parameterTypes.map { type ->
                if (isInt(type)) {
                    if (firstInt) MAX_TASKS.also { firstInt = false } else INVALID_DISPLAY
                } else {
                    // Only cards that Recents would show; keep intent extras off
                    firstBoolean.also { firstBoolean = false }
                }
            }.toTypedArray()
            method.isAccessible = true
            val list = method.invoke(service, *args) as? List<*> ?: return null
            val cards = HashMap<Int, String>()
            for (info in list) {
                if (info == null) continue
                val taskId = info.javaClass.getField("taskId").getInt(info)
                val pkg = GenericSwipeHook.readPackageFromObject(info) ?: continue
                if (taskId > 0) cards[taskId] = pkg
            }
            Logger.info("OpenCards", "Open cards=${cards.size} $cards")
            return cards
        } catch (t: Throwable) {
            Logger.debug("OpenCards", "query failed: ${t.message}")
            return null
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    /** Every installed home (launcher) package. They own a task but are never "cards" to kill. */
    fun homePackages(): Set<String> {
        val token = Binder.clearCallingIdentity()
        try {
            val at = Class.forName("android.app.ActivityThread")
            val app = at.getMethod("currentApplication").invoke(null) as? Context ?: return emptySet()
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            return app.packageManager.queryIntentActivities(home, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        } catch (t: Throwable) {
            Logger.debug("OpenCards", "homePackages failed: ${t.message}")
            return emptySet()
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    private fun isInt(c: Class<*>): Boolean =
        c == Int::class.javaPrimitiveType || c == Integer::class.java

    private fun isSupported(c: Class<*>): Boolean =
        isInt(c) || c == Boolean::class.javaPrimitiveType || c == java.lang.Boolean::class.java
}
