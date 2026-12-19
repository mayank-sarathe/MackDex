# MackDex

A desktop shell for Android tablets and phones. Use a keyboard and mouse (or touch) with a top system bar, an app dock, floating windows and a layout that matches the desktop you already know.

**Status:** first release, 0.1.0. Tested on one device so far (Redmi Pad Pro 5G, Android 16, HyperOS 3). See [CHANGELOG.md](CHANGELOG.md) and [ROADMAP.md](ROADMAP.md).

## Features

- **Four layouts**, switched in one tap:

  | Layout | Familiar to |
  |---|---|
  | Bar + Dock | macOS, Zorin OS |
  | Centred taskbar | Windows 11 |
  | Classic taskbar | Windows 10 |
  | Shelf | ChromeOS |

- **Control panel** with volume and brightness sliders and cards for Wi-Fi, Bluetooth, Night Light, Dark Style, Airplane Mode and Do Not Disturb.
- **Notification centre** with a calendar, today's events, world clocks and optional weather.
- **App drawer** with search and folders.
- **Floating windows**, keyboard shortcuts and mouse support.
- **Desktop and tablet mode** switch as a Quick Settings tile.

## Requirements

- Android 11 or newer
- Accessibility and notification access
- Recommended: [Shizuku](https://shizuku.rikka.app) for system toggles and freeform windows. Root is optional.

## Setup

1. Install the APK and open MackDex.
2. Grant the two required permissions it asks for: display over other apps, and the MackDex accessibility service.
3. Recommended: install [Shizuku](https://shizuku.rikka.app), start it, then tap the Shizuku button in MackDex's permissions dialog. This grants the remaining permissions in one step and tells you if any failed.
4. Without Shizuku, grant them from a computer instead:

   ```
   adb shell pm grant io.github.mackdex android.permission.WRITE_SECURE_SETTINGS
   adb shell settings put global enable_freeform_support 1
   ```

5. Add the "MackDex desktop" tile to Quick Settings to switch between desktop and tablet mode.

Shizuku has to be started again after every restart of the device. With the device on USB, `scripts/start-shizuku.sh` does it.

## Build

Needs JDK 17 and the Android SDK (platform 36).

```
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

## Credits and licence

MackDex is a modified version of [Smart Dock](https://github.com/axel358/smartdock) by axel358 and contributors. Smart Dock is licensed under the [GNU GPL v3](LICENSE), and so is MackDex. See [NOTICE](NOTICE) and [Contributors.md](Contributors.md).
