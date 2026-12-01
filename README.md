# iOS Control Center – LSPosed module (SystemUI)

**Supports Android 13 and Android 14** (AOSP-based SystemUI). Class/method names that differ between the two
versions are resolved at runtime with fallbacks (see `MainHook.java`).

Dual-window shade like OEM ROMs, built against AOSP SystemUI (A14 layout, A13 fallbacks):

* **Right side pull-down** (status bar, or top edge on lockscreen) -> custom iOS 16 style Control Center
  window: connectivity block, Now Playing card, quick tiles block, brightness + volume sliders,
  flashlight / timer / calculator / camera. Blur + dim background, drag to open, swipe up / tap outside to close.
* **Left side pull-down** -> custom iOS style **Notification Center** window (v1.3): big clock + date, glass
  notification cards (app icon, title, text, time), tap to open, swipe sideways to clear, "Clear all" button,
  blur + dim background, swipe up / tap outside to close. Content is hidden on a secured lockscreen unless the
  notification is public. Notifications come from SystemUI's own `NotificationListener` (hooked), no extra permission.
  Turn it off in the module app to fall back to the stock shade (QS removed + clock).

## v1.3
New `NotificationCenter*.java` + `NotifSource.java`. Debug with LSPosed logs, filter `IosCC`
(`no NotificationListener hook point found` means the list source failed).

## v1.2 layout
Status icons (top right: signal bars, Wi-Fi, battery %), then the 4-column glass grid:
connectivity 2x2, media 2x2 (AirPlay icon, "Not Playing", rewind / play / fast-forward),
rotation lock + mirroring 1x1, "Do Not Disturb" 2x1 pill, brightness + volume capsules, bottom row
flashlight / timer / calculator / camera.

**Edit tiles:** long-press empty space in the Control Center. Drag tiles to rearrange, tap the red minus
to remove, tap anything under "All controls" to add it. Saved instantly (Settings.Secure `ioscc_tiles`).
Add new tiles in `Tiles.java`.

Volume / brightness sliders now coalesce writes on a background thread (no binder call per touch event).

## Build (GitHub Actions)
1. Push this folder to a new repo (**do not include `gradle_pack/` or any `.pk8/.pem` key**).
2. Actions -> "Build module" -> download the artifact `iOS-ControlCenter-LSPosed` (APK).

## Install
1. Install the APK, open LSPosed -> Modules -> enable **iOS Control Center**, scope **System UI**.
2. Restart System UI (button inside the module app, or reboot).
3. Open the module app to change split position (default 50%), blur, or turn parts off.

## Debugging
LSPosed -> Logs -> filter `IosCC`. Every hook is wrapped separately, a failing hook logs
`[IosCC] hook '<name>' failed` and the rest keep working.

Hook points (all in `MainHook.java`): `PhoneStatusBarView.onTouchEvent/onInterceptTouchEvent`,
`NotificationShadeWindowView.dispatchTouchEvent`, `ShadeExpansionStateManager.onPanelExpansionChanged`,
`NotificationPanelViewController.onFinishInflate`, `QuickSettingsController.{getUnlockedStackScrollerPadding,
calculateNotificationsTopPadding,isExpansionEnabled}`, `QSFragment.onViewCreated`, `CommandQueue.animateCollapsePanels`.

## Android 13 notes
On A13 the QS logic lives in `NotificationPanelViewController` (no `QuickSettingsController`), and the expansion
manager may be `PanelExpansionStateManager`. The module hooks whichever exists. If something is off, check
LSPosed -> Logs (`IosCC`) for `no ... hook point found` lines and send them.
Heavily customised ROMs (MIUI/HyperOS, OneUI) use different SystemUI classes and may not work.
