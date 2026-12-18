# Changelog

## Unreleased

### Added

- **Dock strip:** in desktop mode the dock sits in the strip Android keeps free for navigation buttons, so apps end above it instead of running underneath. Can be turned off in Dock settings.
- **Recent apps** button in the top bar.
- **Global menus:** the top bar starts with the MackDex logo, then the name of the app in front and File, Edit, View, Go, Window and Help menus with the actions that work for any app.
- **Finder:** the file manager appears as Finder, keeps the first place in the dock, and is followed by a Launchpad button and a divider.
- **macOS-style menus:** fixed-width menus with separators, section headers and shortcut hints; the logo opens a system menu with settings, layout, tablet mode, screenshot, shut down and lock.
- **Control Centre after macOS:** toggle tiles whose round icon turns blue when on, Display and Sound tiles with thick pill sliders, and a row of quick actions.
- **Notification Centre after macOS:** a column at the right edge with notifications on top and the calendar, events, world clocks and weather below, each as its own tile over the desktop.
- **Dock labels:** with a mouse, the dock names the item under the pointer.
- **Finder on the desktop:** with no app in front the menu bar belongs to the desktop, named Finder, with its own File and Finder menus.
- **Looks tuned against YukiOS's themes:** a glass dock with dot indicators for Bar + Dock, Windows-style line indicators with an accent for the app in front, darker Windows 10 bar, and a round-cornered ChromeOS shelf.
- **Framed floating windows:** the title bar is the top edge of a frame drawn around the window, so bar and window read as one piece.
- **MackDex logo as the app icon**, dark on white in light mode and light on dark in dark mode.
- **Minimise like macOS:** a floating window is tucked away on its own and comes back from its dock icon at the same size and place; other windows stay where they are.
- **Title bars like a desktop:** a floating window carries its own title bar with back, forward, minimise, maximise and close, and dragging that bar moves the window. A maximised app has the same buttons in the bar across the top of the screen, in every layout.
- **Windows 11, Windows 10 and ChromeOS looks** for the three taskbar layouts: their own launcher button, search, Task View, flat or pill tray, two-line clock and a show-desktop edge, in place of the plain dock. They use the dock strip too.

### Fixed

- Window buttons and the app name now appear for every app, including Settings, and for floating windows. The front app is read from what is on screen, so this no longer depends on Shizuku.
- MackDex's own settings screen now has window buttons, and Home returns from it to the desktop.
- The dock strip no longer shows on the lock screen.
- Other home screen apps no longer appear in the dock as running apps.

## 0.1.0

First MackDex release. It is based on Smart Dock 1.15.0 and keeps its windowing, dock and settings.

### Added

- **Layouts:** Bar + Dock (top system bar with a floating apps-only dock), Centred taskbar, Classic taskbar and Shelf, switched from Appearance or the MackDex menu.
- **Top bar:** MackDex menu, focused app name, centred date and clock, and a tray with notifications, volume, Bluetooth, Wi-Fi and battery.
- **Window buttons:** back, forward, minimise, maximise or restore to a floating window, and close for the app in front, in the top bar.
- **Control panel:** volume and brightness sliders, screenshot, settings, lock and power, and cards for Wi-Fi, Bluetooth, Night Light, Dark Style, Airplane Mode and Do Not Disturb.
- **Notification centre:** notification cards, a month calendar, today's events, world clocks, and weather from Open-Meteo that is off until you turn it on.
- **App drawer:** search across all apps, and apps sorted into folders that you can rearrange.
- **Desktop and tablet mode:** a Quick Settings tile that makes MackDex the home screen and hands it back to the device launcher.
- **Shizuku setup:** one tap grants the permissions MackDex needs and reports any that failed.

### Changed

- Works on Android 15 and 16, including navigation bar height and freeform launch fallbacks.
- New app icon.

### Known limits

- Tested on one device: Redmi Pad Pro 5G with Android 16 and HyperOS 3.
- The system toggles, the desktop tile and the Wi-Fi name need Shizuku, which must be started again after each restart of the device.
- The top bar stays on screen over full-screen video and games.
- In the three taskbar layouts Android's own status bar is still visible.
