# Code audit, December 2026

Every Kotlin file under `app/src/main/java` (about 20,800 lines), the manifest and the build files were read line by line, in eight parts. This file records what was found, what was fixed, and what is still open. It is a working list: an item moves from Open to Fixed only after the change builds and, where the tablet can show it, was checked there.

Not covered: the vendored Termux modules (`terminal-emulator`, `terminal-view`), the layout XML, and the bundled zsh.

## Fixed

### Stability

| Defect | Where |
|---|---|
| The system can call `onConfigurationChanged` on the dock service before it is connected (right after the app is killed and restarted). The service touched a dock that did not exist yet and crashed, twice in a row, which delayed the desktop coming back. | `DockService.onConfigurationChanged` |
| A media notification whose action icon is not a resource (a bitmap or file icon) crashed the whole shell every time it was posted. | `NotificationLayout`, `NotificationAdapter`, `AppUtils.actionIcon` |
| A failed adb step while starting the helper (the daemon restarting, Wi-Fi dropping) was an uncaught exception on a background thread and killed the app. | `Engine.ensureStarted` |
| A task listed without a base activity crashed the running-apps update. | `AppUtils.getRunningTasks` |
| Number settings typed by the user (dock height, columns, hot-corner delay and others) were parsed without a check; an empty or non-numeric value stopped the service from starting, and a bad value in a settings dialog crashed on OK. | `DockService.prefInt/prefFloat`, preference fragments |
| Starting an activity that does not exist or is not open to other apps (a Spotlight settings result, a link nothing handles) threw inside the service. | `DockService.launchApp` |
| The crash handler could hang the process (bars frozen on screen) if building the report failed, and could reopen the report screen in a loop for a crash at start-up. It also wrote nothing to the log. | `App` |
| `removeView` on the app menu after a rebuild while it was open; `removeView(null)` on the power menu; a hot-corner check dereferencing a view that had been removed. | `DockService` |
| A failed answer from the helper made the service forget where every minimised window was, leaving them parked off screen. | `DockService.restoreMinimized` |
| Terminal: "Copy all" before the shell had attached was a null dereference. | `TerminalActivity` |

### Leaks

| Defect | Where |
|---|---|
| Rebuilding the shell (layout change, display change, navigation-mode change) left three overlay windows behind every time: one exception while removing the closed app menu skipped the hot corners and the notification window. | `DockService.removeAllViews` |
| Folder popup, notification banner, power menu, drag ghost, Task View, app switcher, Start menus, Spotlight, clipboard, emoji picker, snipping overlay, widget board and tray overflow were not taken down on a rebuild or when the service stopped. | `DockService.removeAllViews`, `closedWith` |
| A listener registered with the helper object kept every stopped dock service (and all its views) alive for the life of the process. | `Engine.removeReadyListener` |
| The notification listener kept calling a stopped dock service and kept it alive. | `DockService.onDestroy` |
| Four broadcast receivers were never unregistered; the desktop's receiver likewise. | `DockService`, `LauncherActivity` |
| Coroutines started by the service could not be cancelled and went on acting after it stopped. | `DockService.serviceScope` |
| The thread that moves a dragged window was never stopped. | `DockService` |
| Two handlers were not cleared when the service stopped, so a pending tick could add a window afterwards. | `DockService.onDestroy` |
| One failing step in `onDestroy` skipped everything after it, including removing the windows. | `DockService.onDestroy` |
| Every opening of Spotlight leaked its whole window: the long-lived adapter kept each old list attached. | `Spotlight.hide` |
| Every search in Launchpad added one more scroll listener. | `DockService.pageDotListener` |
| The clipboard's shared reference kept a stopped service alive. | `ClipboardHistory.stop` |
| Helper: snapshot bitmaps (tens of megabytes each) were never released; a socket was left open on every failed call; one thread per connection with no limit. | `EngineMain`, `Engine.connect` |

### Battery and processor

| Defect | Where |
|---|---|
| Showing or hiding the dock cancelled everything queued on a shared handler: the weather refresh (it loaded once and never again), the helper-ready hook, a pending snip. | `DockService.hideDockRunnable` |
| During every window change the service asked the helper for the task list about 30 times a second, and the answer could never be used: the helper did not send where a task was or whether it was showing. The helper sends both now, one answer is shared for 100 ms, and tracking stops once the window has settled. | `EngineMain.tasks`, `ActivityManagerWrapper`, `DockService.frontAppTick` |
| The tray polled the radios and redrew every second with the screen off or the bar hidden. | `DockService` tray tick |
| The helper's watchdog started two processes every four seconds, all day, to see whether the app was alive. It reads one small file now and only runs commands once the app is gone. | `EngineMain.watch` |
| Desktop widget cards kept refreshing (every 1, 2 and 5 seconds) with an app in front or the screen off. | `WidgetCards.refreshWhileShown` |
| The Wi-Fi and Bluetooth pages left their refresh loops running after Back, one more set per visit, until the panel closed. | `RadioPages` |
| An icon's dominant colour was worked out by drawing the icon into a bitmap on every list bind. | `ColorUtils` |
| Each key typed in the Windows 10 Start menu rebuilt the live tiles (weather, calendar, clock). | `Win10StartMenu` |
| Spotlight ran a contacts and a files query for every key typed, including ones already out of date. | `Spotlight` |
| Calls to the helper from the main thread waited up to four seconds each, with no pause after a failure. | `Engine` |
| Unpacking zsh's function files (about a thousand files) ran on the main thread at the first terminal start. | `TerminalActivity` |
| Saving a snip compressed a full-screen picture on the main thread. | `ScreenSnip` |

### Correctness

| Defect | Where |
|---|---|
| The watchdog treated a command that failed as an empty answer. A failed read of the accessibility list would have rewritten it with only MackDex in it, dropping other apps' services; one failed `pm path` ended the helper. It also retried for ever at full pace. | `EngineMain.watch`, `EngineMain.sh` |
| A helper started by an older build kept running after an update. | `Engine.buildStamp`, `EngineMain.PROTOCOL` |
| Desktop icon menu: App info, Uninstall and Freeze used the app's name where its package was needed, so they did nothing. | `LauncherActivity` |
| The bottom hot corner tested the top corner and never fired; under a full-width taskbar its window was also covered by the bar and could not be reached. | `DockService.createHotCorners` |
| Releasing Alt or Cmd did not pick the highlighted window in the app switcher. | `DockService.onKeyEvent` |
| Right-click on a dock icon did nothing (its handler was replaced by the drag handler). | `DockAppAdapter` |
| Account: asking for another tab while the window was open was ignored; resizing the window lost what was typed. | `AccountActivity`, manifest |
| A desktop note that was cleared came back. | `LauncherActivity.saveNotes` |
| White could not be chosen as a theme colour. | `ColorUtils.toColor` |
| The drawer kept highlighting the old query after it was shortened to one character. | `AppAdapter.filter` |
| The Windows 10 Start rail needed two taps to open after it had been left open. | `Win10StartMenu` |
| A second snip request before the first capture arrived could leave a frozen full-screen overlay. | `ScreenSnip` |
| A pasted wall of signs or brackets overflowed the stack in Spotlight's calculator. | `Calculator` |
| The last position of a dragged window could be lost between two threads. | `DockService.pendingMove` |

### Privacy and security

| Defect | Where |
|---|---|
| A Wi-Fi password was written to the log when the connect command failed. | `RadioPages.shell` |
| The adb key the tablet trusts for MackDex, and the helper's secret, were included in cloud backup and device transfer. | `backup_rules.xml`, `data_extraction_rules.xml` |
| Whatever listened on port 5555 was taken for the debug daemon. Another app that took the port first after a restart would have been handed MackDex's commands. The port is used only when Android reports the daemon is listening there. | `AdbShell.plainPortTrusted` |
| Discovery took the first Wireless debugging service on the network, which could be another device's. | `AdbPairing.isThisDevice` |
| Another app could open the welcome pages (marking them as seen) or force the layout chooser. | `DeviceUtils.startedByMackDex` |

### Removed

`WifiScanResultAdapter` (unused).

## Open

Ordered by how much they matter. None of these was changed.

**Security**

- The debug daemon listens on TCP 5555 on every network interface until reboot. Tested on the tablet: Android refuses to let the shell user limit it to the device (`service.adb.listen_addrs` cannot be set), and closing the port again restarts the daemon, which ends the helper. So it stays, behind a setting (Advanced, "Keep window control when Wi-Fi is off") and explained in the README. Only adb's key check, and the "Allow USB debugging?" prompt, stand between the network and a shell.
- Over Wireless debugging the daemon presents a throw-away certificate, so there is nothing to pin: another app on the device that announces a look-alike service could be handed MackDex's commands in the short time after a restart before the daemon is in TCP mode. The helper cannot be started that way, so its secret is of no use to that app.
- Terminal, Account and the desktop are still exported (the shell needs that to move their windows). Nothing in a start from another app is acted on any more, but another app can still open them.
- The adb key is a file in app storage, not in the Keystore. It is out of backups now; moving it risks breaking an existing pairing and was left alone.

**Battery and processor**

- The app list and every icon are reloaded on each opening of Launchpad and the Start menus, in four copies of the same code; Spotlight's list goes stale after an install or uninstall.
- Task View and the app switcher decode every snapshot at full screen size.
- The retry loop that looks for the debug daemon never backs off beyond two minutes, and switches Wireless debugging off and on each time.
- Weather: no pause after a failure, no fallback to the last forecast, hours wrong for a city in another time zone.
- Now Playing and Clipboard cards poll every two seconds instead of listening.
- Desktop widgets are rebuilt on every return to the desktop.
- Notification centre rebinds everything on every notification event.
- The dock label looks the app name up on every hover move.

**Correctness**

- Releasing the Windows key after a shortcut (Win+V, Win+E) also toggles the app menu.
- Alt+arrow window snapping and the power menu's shut down and restart go through a root-only path and do nothing without root; the working path through the helper exists beside them.
- The first privileged action after a process start can be refused as "no shell access".
- The adb output reader drops data when a packet is split across two messages.
- App switcher: after closing a window with Q the tiles and the list can disagree.
- World clocks and the calendar card do not update on their own.
- The top bar can stay hidden when the screen is woken before the lock engages.
- The accessibility-list editing is hard-coded to the main package name, so a build with a package suffix edits the wrong entry.
- The launch bounce can tear down the dock magnifier mid-hover.

**Structure**

- `DockService.kt` was 5,960 lines and is now about 3,100. Taken out of it, each behind a small interface and checked on the tablet in between: the network and tray status (`TrayStatus`, `NetworkStatus`), the bar and taskbar menus (`ShellMenus`), the notification banner (`NotificationBanner`), the keyboard shortcuts (`ShortcutRouter`, `AltShortcuts`), the power menu (`PowerMenu`), the app and dock icon menus (`AppContextMenus`), the Start-menu launchers (`LauncherMenus`), the window actions (`WindowActions`), Launchpad (`Launchpad`), front-window detection (`FrontWindow`), the title bar that rides on floating windows (`FloatingTitleBar`) the menu-bar, logo and green-button menus (`GlobalMenus`) the app drawer with its search and favourites (`AppDrawer`) the look of the Windows and ChromeOS taskbars (`TaskbarStyle`) and the top bar (`TopBar`). The old quick-settings panel, which could not be opened any more, was deleted together with three unused layouts. Still inside it, in order of size: building the dock (about 260 lines), service start-up (`onServiceConnected`, about 150) and the running-task list. They are tied to the bar views and to each other, so each needs the same one-at-a-time treatment.
- `proguard-rules.pro` has a keep rule swallowed by a comment and none for the helper's entry point; harmless while minify is off.
- `settings.gradle` still lists the closed `jcenter()` repository; `RestrictionBypass` is an unused dependency.
