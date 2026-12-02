# Swipe-Kill

An LSPosed module (libxposed API 102) for generic Android. When a card is swiped away from
Recents (or "Clear all" is pressed), the app behind it is force-stopped after a short delay.
A package list plus a work mode decides which apps are affected.

## How it works

```
Recents swipe / Clear all
        │  (hook in system_server)
        ▼
 read open cards (taskId -> package) ──► other cards of the same package left? ──► skip
        │ last card of the package
        ▼
 KillScheduler: wait killDelayMs (default 3s) ──► package comes back to foreground? ──► cancel
        │
        ▼
 KillPolicy (config from the last Apply) ──► IActivityManager.forceStopPackage
        │
        ▼
 kill count +1 (hook memory) ──► reported to the app UI
```

### What is hooked (`hook/`)

Scope: `android` (System Framework) and the module itself. Everything runs in `system_server`.

| Hook | Where | Purpose |
|------|-------|---------|
| `GenericSwipeHook` | `ActivityTaskManagerService.removeTask` | A card was swiped away |
| `GenericSwipeHook` | `ActivityTaskManagerService.removeAllVisibleRecentTasks` | "Clear all" |
| `ForegroundMonitorHook` | ATMS `setResumed*` / `setFocusedTask` / `resumeTop*` | The app came back, cancel its pending kill |
| `HookEntry` | `ModuleStatus.isXposedActive` in the module app | Lets the UI show "Module Enable" |

`removeTask` only receives a taskId, and the task is gone right after the call. So before
`proceed`, `OpenCards.query` asks ATMS (`getTasks`, visible-in-Recents tasks only) for every open
card and its package. This is an active query made by the module; nothing else is hooked to read
the Recents list.

- Swipe: the swiped taskId is looked up in that list. Package not found → skip. Another card of
  the same package still open → skip. Otherwise it is the last card and goes on to kill.
- Clear all: every package in the list goes to kill, except the module, SystemUI and home
  (launcher) apps.

### Kill (`core/`)

- `KillScheduler`: skips system apps, ignores a package that is already pending, checks
  `KillPolicy`, then waits `killDelayMs`. `ForegroundMonitorHook` can cancel it in that window.
  The policy is checked again right before executing.
- `KillPolicy`: module enabled, then `WHITELIST` → kill apps **not** in the list,
  `BLACKLIST` → kill only apps in the list. System apps are always protected (`SystemAppGuard`).
- `RootKillExecutor`: calls `IActivityManager.forceStopPackage` inside `system_server` (no su
  needed). `su` is only a fallback and normally unavailable there.

### Configuration

The UI edits a **draft**; the hook only ever uses the **applied** snapshot.

- `ConfigStore` (SharedPreferences `swipe_kill_config`) keeps both sets of keys: draft
  (`work_mode`, `selected_packages`, `logging_enabled`, ...) and applied (`applied_*`).
- Ticking apps, switching the work mode or the Logging menu item only changes the draft. The
  **Apply** button appears while draft ≠ applied. Apply copies draft → applied and bumps the
  version, together with a snapshot of kill counts.
- The hook reads the applied snapshot on every kill decision (`HookConfigCache`): first
  `ConfigProvider` (`content://com.observerkei.swipekill.config`), then the module's prefs directly. The
  result lives in `HookRuntimeState` (memory of `system_server`).
- Pull-to-refresh makes the hook side win: the applied snapshot overwrites the draft, so the list,
  work mode toggle and Logging item show what the hook is really using, and Apply disappears.
- Logging (menu → Logging) gates `debug` and `info` logs, in the app and in the hook once applied.
  Warnings and errors always print. Filter with `logcat | grep SwipeKill`.
- Import / Export (menu) use `ConfigCodec` (JSON, `schemaVersion` 1).

### Kill counts

Counted in `HookRuntimeState` (memory, lost on reboot). After each kill the hook inserts into
`KillStatsProvider`, which fills the app's in-memory `KillStatsStore` for the badge in the list.

### App list (`ui/`, `data/`)

User apps only; system apps are never listed. Selected (applied) apps sort first. Icons use the
launcher-style `getActivityIcon`, so icon-pack modules (e.g. GlobalIconPack) can replace them.

## Project layout

```
config/  ModuleConfig, ConfigStore, ConfigRepository, ConfigProvider, ConfigCodec, KillStatsProvider
core/    KillScheduler, KillPolicy, RootKillExecutor, SystemAppGuard, KillStatsStore, PendingKill
hook/    HookEntry, HookInstaller, GenericSwipeHook, OpenCards, ForegroundMonitorHook,
         HookConfigCache, HookRuntimeState
ui/      MainActivity, AppListViewModel, AppListAdapter
data/    AppRepository, AppInfo
util/    Logger, ModuleStatus, ThemeHelper
```

`SwipeHook` and `MiuiCompat` (ProcessSceneCleaner approach) are not installed by `HookInstaller`.

## Build and use

1. Build the `app` module with Gradle and install the APK.
2. In LSPosed, enable the module with **System Framework** in scope, then reboot.
3. Open the app, choose the work mode, tick apps, press **Apply**.
