package com.observerkei.swipekill.core

import android.os.Handler
import android.os.Looper
import com.observerkei.swipekill.config.ModuleConfig
import com.observerkei.swipekill.util.Logger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * After a swipe is detected, wait [ModuleConfig.killDelayMs] (default 3s).
 * If the app is still considered background (pending not cancelled) and policy
 * still matches, execute kill on the hook side.
 */
class KillScheduler(
    private val configProvider: () -> ModuleConfig,
    private val killExecutor: (com.observerkei.swipekill.core.PendingKill) -> Unit
) {

    private val handler = Handler(Looper.getMainLooper())
    private val pending = ConcurrentHashMap<String, com.observerkei.swipekill.core.PendingKill>()
    private val sequence = AtomicLong(0)

    fun schedule(
        packageName: String,
        uid: Int,
        userId: Int,
        pid: Int,
        originalMethod: Any?,
        originalThisObject: Any?,
        originalArguments: Array<Any?>?
    ) {
        val isSystem = _root_ide_package_.com.observerkei.swipekill.core.SystemAppGuard.isSystemApplicationInSystemServer(packageName, null)
        if (isSystem) {
            Logger.info("KillScheduler", "Skip system app: package=$packageName")
            return
        }

        val existing = pending[packageName]
        if (existing != null && existing.state.get() == _root_ide_package_.com.observerkei.swipekill.core.PendingKill.State.PENDING) {
            Logger.debug("KillScheduler", "Duplicate pending ignored: package=$packageName")
            return
        }

        val config = configProvider()
        if (!_root_ide_package_.com.observerkei.swipekill.core.KillPolicy.shouldKill(packageName, config, isSystemApplication = false)) {
            return
        }

        val task = _root_ide_package_.com.observerkei.swipekill.core.PendingKill(
            packageName = packageName,
            uid = uid,
            userId = userId,
            pid = pid,
            originalMethod = originalMethod,
            originalThisObject = originalThisObject,
            originalArguments = originalArguments,
            sequenceId = sequence.incrementAndGet()
        )
        pending[packageName] = task

        val delay = config.killDelayMs.coerceAtLeast(0L).let {
            if (it == 0L) ModuleConfig.DEFAULT_DELAY_MS else it
        }
        Logger.info("KillScheduler", "Kill scheduled: package=$packageName, delay=${delay}ms")

        handler.postDelayed({ executePendingKill(task) }, delay)
    }

    fun cancelForPackage(packageName: String) {
        val task = pending[packageName] ?: return
        if (task.tryCancel()) {
            pending.remove(packageName, task)
            Logger.info("ForegroundMonitor", "Pending kill cancelled: package=$packageName")
        }
    }

    fun cancelForProcess(packageName: String, uid: Int, pid: Int) {
        val task = pending[packageName] ?: return
        if (_root_ide_package_.com.observerkei.swipekill.core.ProcessIdentity.isSameProcess(task, packageName, uid, pid) && task.tryCancel()) {
            pending.remove(packageName, task)
            Logger.info("ForegroundMonitor", "Pending kill cancelled for process: package=$packageName")
        }
    }

    fun cancelAll() {
        for ((_, task) in pending) {
            task.tryCancel()
        }
        pending.clear()
    }

    private fun executePendingKill(task: com.observerkei.swipekill.core.PendingKill) {
        if (!task.tryStartExecute()) {
            Logger.debug("KillScheduler", "Task not pending, skip: package=${task.packageName}")
            return
        }
        try {
            val config = configProvider()
            val isSystem = _root_ide_package_.com.observerkei.swipekill.core.SystemAppGuard.isSystemApplicationInSystemServer(task.packageName, null)
            if (!_root_ide_package_.com.observerkei.swipekill.core.KillPolicy.shouldKill(task.packageName, config, isSystemApplication = isSystem)) {
                Logger.info("KillScheduler", "Policy no longer matches, skip: package=${task.packageName}")
                return
            }
            // At this point the pending was not cancelled → still treated as background
            Logger.info("KillExecutor", "Executing root kill: package=${task.packageName}")
            killExecutor(task)
            Logger.info("KillExecutor", "Kill finished: package=${task.packageName}")
        } finally {
            task.markCompleted()
            pending.remove(task.packageName, task)
        }
    }
}
