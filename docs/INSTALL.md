# Installing MackDex

This guide follows a real first-time install of MackDex from the GitHub release onto a Xiaomi
tablet (HyperOS 3, Android 16), starting from nothing. It was written for 0.2.5 and rechecked for 0.3.8; the
screens have not changed. Other brands word some screens differently;
where this guide says "Xiaomi", the step is likely different elsewhere.

You need Android 11 or newer and a Wi-Fi connection for the last step. You do not need a computer.

## 1. Download

1. On the tablet, open the [latest release](https://github.com/mayank-sarathe/MackDex/releases/latest) in Chrome.
2. Tap `MackDex-<version>.apk`. Chrome says **File might be harmful**: this appears for every APK. Tap **Download anyway**.

## 2. Install

1. Open the downloaded file from Chrome's download list (or the notification).
2. The first time, Android shows **Install unknown apps** for Chrome. Switch on **Allow from this source** and press back.
3. **If Google Play Protect blocks it** ("App blocked to protect your device", then "App not installed"):
   MackDex asks for accessibility and notification access, and Google blocks apps outside the Play Store that
   ask for those in some regions (seen in India). This block has no "Install anyway" button.
   Open Play Store → your profile picture → **Play Protect** → settings (gear) → switch off **Scan apps with Play Protect**,
   install MackDex, then switch it back on.
4. Tap **Install**, then **Open**.

## 3. First start

MackDex shows **Before you start**. It explains each permission. Do this in order:

1. Tap **Open app settings** (this opens MackDex's App info).
2. Switch on **Allow restricted settings**. On stock Android it is in the ⋮ menu at the top right; on Xiaomi it is at
   the bottom, under **Advanced settings**. Without it Android greys out the accessibility and notification switches.
3. Switch off **Pause app activity if unused** (Xiaomi and some other brands; it is in the same App info screen, above Advanced settings). Otherwise Android can take the permissions back.
4. Go back and tap **Continue**. Android asks to allow notifications: tap **Allow**. MackDex uses a notification to receive the pairing code in step 5.

## 4. Required permissions

**Manage permissions → Required.** Tap each row's icon, then **Grant**:

| Permission | What to do |
|---|---|
| Display over other apps | Pick MackDex in the list, switch on **Allow display over other apps**. |
| Accessibility service | Settings opens **Accessibility**. Open **Downloaded apps → MackDex**, switch on **Use MackDex**. On Xiaomi a "Danger" screen counts down 8 seconds: tick **I'm aware of the possible risks**, then press **OK**. |
| Recent apps | Switch on **Permit access to app usage data** (Xiaomi: wait 8 seconds, **OK**). |
| Notification access | Choose MackDex in the list, switch on **Allow notification access** (Xiaomi: wait 8 seconds, **OK**). |

When Accessibility turns on, the MackDex top bar and dock appear straight away.

## 5. Advanced access (recommended)

Advanced access lets MackDex grant itself the permissions that Android otherwise only gives to a computer (adb), such as
Write secure settings. It uses Wireless debugging on the tablet itself. **Do the first three items once, before you start;
Android closes the pairing dialog the moment you leave Settings, which is why the code is typed in a notification.**

Before you begin: connect to Wi-Fi, allow restricted settings and notifications (step 3), and switch on Developer options
(Settings → About tablet → tap the build / OS version seven times).

1. **Manage permissions → Optional → Advanced access → Grant**. This opens the **MackDex Helper** page (also under Settings → Advanced → MackDex Helper). It shows whether the helper is running.
2. Under **Start via Wireless debugging**, tap **Pairing**. Developer options opens, and a MackDex notification with **Enter code** appears.
3. In Developer options, open **Wireless debugging** and switch it on.
4. Tap **Pair device with pairing code**. A six-digit code shows. **Do not leave this screen.**
5. Pull down the notification shade, expand the MackDex notification, tap **Enter code**, type the six digits and press Enter.
6. The notification says "Pairing...". After about 20 seconds the helper starts. The MackDex Helper page says **MackDex Helper is running**, and Advanced access and **Write secure settings** show a tick under **Optional**. If it does not start by itself, tap **Start** on the page; the Starter window shows what happens.

No Wi-Fi debugging on your device? The page's **Start by connecting to a computer** card shows the three adb commands to run once (the last one, `adb tcpip 5555`, is what lets MackDex reach the debug daemon). If Android asks "Allow USB debugging?" for MackDex, tap Allow.

If the notification does not appear, check that MackDex is allowed to send notifications (step 3).

## 6. Switch the desktop on

MackDex becomes your home app through the **MackDex desktop** Quick Settings tile:
open Quick Settings, tap **Edit**, scroll to **App toggles**, tap the **+** on **MackDex desktop**, tap the tick, and then tap the tile. On Android 13 and newer MackDex also offers to add the tile itself after setup: tap **Add**. Once MackDex has its helper running it also moves the tile to the first screen of Quick Settings by itself, so it is one tap away. If you started MackDex from a computer, add the tile by hand as above; it is moved to the front once the helper starts. (Tested on a clean install: the tile appears under App toggles, and one tap switches the desktop on.) The first time, MackDex shows
**Choose your desktop** (macOS, Windows 11, Windows 10, ChromeOS). You can change it later under **Appearance**.
Tap the tile again to go back to the normal launcher.

## 7. Optional: the terminal and its packages

The terminal works as soon as MackDex is installed: zsh, `jq` and `less` are inside the app. Everything below is optional.

1. **Open it:** the Terminal icon in the dock, the Start menu or launcher, Spotlight, or the desktop menu, Terminal.
2. **Shell level (`sudo`, `mdx`):** needs step 5 (Advanced access) done once. The first time you run one, MackDex asks you to create a password, typed in the terminal with one `*` per key.
3. **Oh My Zsh and plugins (themes, autosuggestions, syntax colouring):** Terminal menu, **Oh My Zsh**, **Download and install**. One download from github.com over HTTPS; MackDex unpacks it itself.
4. **Termux (for `tx` and a package manager):** install Termux from F-Droid or the Termux GitHub releases (not the Play Store build). Then in MackDex's terminal type `tx --setup` and tap **Set up**. If your Termux is a build MackDex cannot edit, the page shows one line to paste into Termux once.
5. **More:** [TERMINAL.md](TERMINAL.md) explains each part, the optional Termux bridge, and how it compares with Termux + Shizuku + rish.

## If something goes wrong

* **Stock launcher shows after a restart.** Open MackDex once. Check that **Pause app activity if unused** is still off and that
  Autostart is allowed for MackDex (Xiaomi: Settings → Apps → MackDex → Autostart).
* **"App not installed".** See step 2.3 (Play Protect). Otherwise uninstall an older build signed with a different key first.
* **Pairing says connection refused.** You left the Settings pairing dialog before typing the code. Close it and start again from step 5.
* **Wireless debugging turned itself off.** Android turns it off when you change Wi-Fi network. Switch it on again; pairing is kept.
* More: [README](../README.md) and the [issue tracker](https://github.com/mayank-sarathe/MackDex/issues).

*Not verified on the test tablet: the Developer options unlock (it was already on). It is a standard Android step.*


## Realme, OPPO and OnePlus (ColorOS, OxygenOS) phones

These refuse the `pm grant` command and some settings changes from a computer until you switch on **Disable permission monitoring** (shown as **USB debugging (Security settings)** on some versions) in Developer options. Switch it on, then run the first two commands from the Helper page again. Pairing from the phone itself works without it, but "Check everything" will show Secure settings, Write settings and Freeform windows as failed until it is on.

## Phones, TVs and monitors

MackDex sizes its bars, dock and menus for the screen they are on: smaller on a phone, larger on a TV or monitor. If you want another size, open Settings, Appearance, Interface size.

When you cast to a TV with Miracast, the TV shows a copy of the tablet's screen. MackDex keeps its normal size on the tablet and does not try to put apps or the dock on the cast screen.

On Xiaomi HyperOS the system reads the Windows/Cmd key before MackDex, so Win alone and Win+A open HyperOS's own deck and control centre. Use **Ctrl+Alt plus the same letter** instead (for example Ctrl+Alt+A for the control panel, Ctrl+Alt+D for the desktop), and **Ctrl+Esc** for the menu.

To change a built-in shortcut, open MackDex, Keyboard, tap the pencil before its switch and press the keys you want. To make a new one (switch layout, open an app and so on), use **Custom shortcuts** at the top of that page.
