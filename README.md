# MackDex

A desktop shell for Android tablets and phones. Use a keyboard and mouse (or touch) with a top system bar, an app dock, floating windows and a layout that matches the desktop you already know.

**Status:** early development. The current build is functionally Smart Dock 1.15.0 under the MackDex name; the new shell is being built on top of it. See [ROADMAP.md](ROADMAP.md).

## Planned layouts

| Layout | Familiar to |
|---|---|
| Bar + Dock | macOS, Zorin OS |
| Centred Taskbar | Windows 11 |
| Classic Taskbar | Windows 10 |
| Shelf | ChromeOS |

## Requirements

- Android 11 or newer
- Accessibility and notification access
- Recommended: [Shizuku](https://shizuku.rikka.app) for system toggles and freeform windows. Root is optional.

## Build

Needs JDK 17 and the Android SDK (platform 36).

```
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

## Credits and licence

MackDex is a modified version of [Smart Dock](https://github.com/axel358/smartdock) by axel358 and contributors. Both are licensed under the [GNU GPL v3](LICENSE). See [NOTICE](NOTICE) and [Contributors.md](Contributors.md).
