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
- Recommended: pair MackDex once with Wireless debugging (built in; no other app, no computer) for window control, Wi-Fi and Bluetooth switches and freeform windows.

## Setup

1. Install the APK and open MackDex.
2. Grant the two required permissions it asks for: display over other apps, and the MackDex accessibility service.
3. Recommended: turn on Developer options and Wireless debugging, then tap the advanced access button in MackDex's permissions dialog and follow the steps. MackDex pairs itself, grants its remaining permissions, and starts its own helper.
4. Without pairing, grant the basics from a computer instead:

   ```
   adb shell pm grant io.github.mackdex android.permission.WRITE_SECURE_SETTINGS
   adb shell settings put global enable_freeform_support 1
   ```

5. Add the "MackDex desktop" tile to Quick Settings to switch between desktop and tablet mode.

After a restart MackDex switches Wireless debugging back on and restarts its helper by itself; no new pairing is needed.

## Build

Needs JDK 17 and the Android SDK (platform 36).

```
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

## Community and contact

- **Discord:** [join the community](https://discord.gg/jEbw6UYEkN) to chat with other users and the developer.
- **Bugs and ideas:** [open an issue](https://github.com/mayank-sarathe/MackDex/issues/new/choose), or use Contact inside MackDex (Start menu, your name, Contact), which opens the same form.
- **Developer:** Mayank Sarathe (Dynamic_Mack) on [GitHub](https://github.com/mayank-sarathe), [Instagram](https://www.instagram.com/dynamic_mack) and [LinkedIn](https://www.linkedin.com/in/mayank-sarathe).

## Credits and licence

MackDex is a modified version of [Smart Dock](https://github.com/axel358/smartdock) by axel358 and contributors. Smart Dock is licensed under the [GNU GPL v3](LICENSE), and so is MackDex. See [NOTICE](NOTICE) and [Contributors.md](Contributors.md).
