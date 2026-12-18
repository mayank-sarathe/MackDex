# MackDex roadmap

MackDex is a desktop shell for Android: a system bar, an app dock, floating windows and a launcher, arranged in the layout you already know from a desktop OS.

## Layouts

A layout is a setting, not separate code: the same bar, dock, launcher and panels, rearranged. Switching keeps open windows.

| Layout | Familiar to | Bars | Launcher | Tray and clock |
|---|---|---|---|---|
| Bar + Dock (default) | macOS, Zorin OS | Top system bar + floating centred dock | Full-screen grid with folders | Top bar, clock centred |
| Centred Taskbar | Windows 11 | One bottom taskbar, icons centred | Centred panel with search and pinned apps | Taskbar right |
| Classic Taskbar | Windows 10 | One bottom taskbar, icons left | Left panel with app list and tiles | Taskbar right |
| Shelf | ChromeOS | Bottom shelf, launcher at left | Bottom-left panel | Shelf right |

Every option a layout sets is also adjustable on its own.

## Surfaces

- **Top bar:** system menu and focused app at left, date and clock centred, tray at right. No app icons.
- **Control panel:** one panel under the tray with volume and brightness sliders and toggle cards (Wi-Fi, Bluetooth, Night Light, Dark style, Airplane mode).
- **Notification centre:** notifications beside a calendar, today's events, world clocks and weather.
- **Dock:** pinned and running apps plus a launcher button. No system icons.
- **App drawer:** search at the top, apps grouped into folders.
- **Windows:** freeform windows with snapping, minimise to dock, hot corners and keyboard shortcuts.
- **Desktop / tablet switch:** a Quick Settings tile that makes MackDex the home screen, or hands back to the device's own launcher.

## Platform limits

- Android apps do not expose menus, so there is no global File/Edit menu; the top bar offers a window menu instead.
- Wi-Fi, Bluetooth, Airplane, Night Light and Dark toggles need Shizuku, root or a one-time ADB grant. Without them, a card opens the system panel.
- The title bar and window buttons on app windows are drawn by Android (or the device maker), not by MackDex.

## Status

- [x] Builds on Linux with JDK 17 and Android SDK 36
- [x] MackDex package, name and attribution
- [x] Shizuku one-tap setup with reported failures; freeform windows enabled
- [x] Android 15/16 robustness fixes
- [x] Desktop / tablet Quick Settings tile
- [x] Top bar and apps-only dock (Bar + Dock layout), first version
- [x] Control panel with sliders, quick actions and toggle cards
- [x] Notification centre with calendar, events, world clocks and opt-in weather
- [x] App drawer with search and folders
- [x] Centred Taskbar, Classic Taskbar and Shelf layouts, first version
- [ ] Own icon and visual identity
- [ ] First tagged release

Tested so far on a Redmi Pad Pro 5G (Android 16, HyperOS 3).
