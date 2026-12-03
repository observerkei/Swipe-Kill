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
| `ForegroundMonitorHook` | ATMS `startActivit*` (+ `LocalService`) | An app is opened again: the package of the started Intent has its pending kill cancelled |
| `HookEntry` | `ModuleStatus.isXposedActive` in the module app | Lets the UI show "Module Enable" |

`removeTask` only receives a taskId, and the task is gone right after the call. So before
`proceed`, `OpenCards.query` asks ATMS (`getTasks`, visible-in-Recents tasks only) for every open
card and its package. This is an active query made by the module; nothing else is hooked to read
the Recents list.

- Swipe: the swiped taskId is looked up in that list. Package not found → skip. Another card of
  the same package still open → skip. Otherwise it is the last card and goes on to kill.
- Clear all: every package in the list goes to kill, except SystemUI and home
  (launcher) apps.

### Kill (`core/`)

- `KillScheduler`: skips system apps, ignores a package that is already pending, checks
  `KillPolicy`, then waits `killDelayMs`. `ForegroundMonitorHook` can cancel it in that window.
  When the delay is over the open cards are read once more: if the package has a card again
  (the app was opened again), the kill is dropped as a second safety net.
  The policy is checked again right before executing.
- `KillPolicy`: module enabled, then `WHITELIST` → kill apps **not** in the list,
  `BLACKLIST` → kill only apps in the list. System apps are always protected (`SystemAppGuard`).
- `RootKillExecutor`: calls `IActivityManager.forceStopPackage` inside `system_server` (no su
  needed). `su` is only a fallback and normally unavailable there.
- The module may kill itself. Nothing is sent to the APK after a kill, so it stays stopped.

### Configuration

The UI edits a **draft**; the hook only ever uses the **applied** snapshot.

- `ConfigStore` (SharedPreferences `swipe_kill_config`) keeps both sets of keys: draft
  (`work_mode`, `selected_packages`, `logging_enabled`, ...) and applied (`applied_*`).
- Ticking apps, switching the work mode or the Logging menu item only changes the draft. The
  **Apply** button appears while draft ≠ applied. Apply copies draft → applied and bumps the
  version, together with a snapshot of kill counts.
- The hook keeps the config in memory (`HookRuntimeState`) and in `/data/misc/com.observerkei.swipekill/swipekill_config.json`
  (restored at boot). Kill decisions only read memory: the APK is never started to read the config.
- The APK asks the hook to reload with a broadcast (`HookSync`, signature permission) in every refresh
  (first one when the screen opens, then each pull-to-refresh) and after every Apply. `ConfigSync` (registered inside `system_server`) then reads the applied snapshot
  from `ConfigProvider` once, saves it and mirrors its kill counts back into the running APK. Only if
  nothing was ever saved, the first kill decision reads the provider once.
- Pull-to-refresh makes the hook side win: the applied snapshot overwrites the draft, so the list,
  work mode toggle and Logging item show what the hook is really using, and Apply disappears.
- Logging (menu → Logging) gates `debug` and `info` logs, in the app and in the hook once applied.
  Warnings and errors always print. Filter with `logcat | grep SwipeKill`.
- Import / Export (menu) use `ConfigCodec` (JSON, `schemaVersion` 1).

### Kill counts

Counted in `HookRuntimeState` (memory, lost on reboot, the hook is the source of truth). A kill never
touches the APK, so a stopped APK stays stopped. When the APK asks for a sync (refresh, Apply) the hook inserts all counts into `KillStatsProvider`, which fills the app's in-memory
`KillStatsStore` for the badge in the list.

### App list (`ui/`, `data/`)

The hook config is pulled once when the screen model is created (app start); after that only
pull-to-refresh pulls, so returning to the app or importing a config never overwrites the draft.

User apps only; system apps are never listed. Selected (applied) apps sort first. Icons use the
launcher-style `getActivityIcon`, so icon-pack modules (e.g. GlobalIconPack) can replace them.

## Project layout

```
config/  ModuleConfig, ConfigStore, ConfigRepository, ConfigProvider, ConfigCodec, HookSync, KillStatsProvider
core/    KillScheduler, KillPolicy, RootKillExecutor, SystemAppGuard, KillStatsStore, PendingKill
hook/    HookEntry, HookInstaller, GenericSwipeHook, OpenCards, ForegroundMonitorHook,
         ConfigSync, HookConfigCache, HookRuntimeState
ui/      MainActivity, AppListViewModel, AppListAdapter
data/    AppRepository, AppInfo
util/    Logger, ModuleStatus, ThemeHelper
```

`SwipeHook` and `MiuiCompat` (ProcessSceneCleaner approach) are not installed by `HookInstaller`.

## Build and use

1. Build the `app` module with Gradle and install the APK.
2. In LSPosed, enable the module with **System Framework** in scope, then reboot.
3. Open the app, choose the work mode, tick apps, press **Apply**.
