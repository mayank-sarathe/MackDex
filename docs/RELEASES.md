# Release history

Every MackDex release since the first one, in plain words. The full list of changes, with the technical detail, is in
[CHANGELOG.md](../CHANGELOG.md); every release and its APK is on the
[Releases page](https://github.com/mayank-sarathe/MackDex/releases).

MackDex started on 18 December 2026 from [Smart Dock](https://github.com/axel358/smartdock) 1.15.0 by axel358 (GPL-3), and
has been rebuilt around four desktops since.

| Version | Date | What it brought |
|---|---|---|
| **0.1.0** | 19 Dec 2026 | First release. Four layouts (Bar + Dock, Centred taskbar, Classic taskbar, Shelf), top bar, window buttons, control panel, notification centre, app drawer, the desktop/tablet Quick Settings tile and the Shizuku setup. Tested on one tablet. |
| **0.2.0** | 20 Dec | Layouts named after what they imitate (macOS, Windows 11, Windows 10, ChromeOS). The first **terminal** (Termux's terminal emulator inside a MackDex window). The red **Support heart** in every dock, a welcome screen, the **Account** page and a redesigned About and Contact, and desktop **widgets** with right-click remove. Works on standard Android, not only Xiaomi. |
| **0.2.1 - 0.2.2** | 20 Dec | Fixed the desktop vanishing when the system killed the app (HyperOS Autostart). A line-by-line audit of the whole code ([AUDIT.md](AUDIT.md)). New **clipboard history**, **pinned files and screen captures**, the **Network gauge** and **Network and SIM** widgets, the ChromeOS status pills, a speed and SIM readout beside the clock, and many leaks and crashes fixed. |
| **0.2.3 - 0.2.5** | 20 Dec | Faster app drawer (icon cache), battery percentage in every layout, working clipboard private mode, a first-run welcome that explains each permission, pairing by notification that works on a fresh install, and the first install guide ([INSTALL.md](INSTALL.md)). The **MackDex Helper** page. |
| **0.2.6 - 0.2.9** | 20 Dec | Navigation style put back when desktop mode ends, no duplicate paired-device entries, the three adb commands for computer setup, pairing on Android 12 and older, the dock service coming back by itself, the desktop tile moving to the front. **MackDex fits the screen it is on** (phones, tablets, TVs) and bars hide what does not fit. |
| **0.3.0 - 0.3.1** | 21 Dec | Casting to a TV no longer treats the cast screen as a second display; the clipboard has one button on ChromeOS; panels stay the right size. |
| **0.3.2** | 21 Dec | **Keyboard shortcuts that work on HyperOS** (Ctrl+Alt plus the letter) and a settings page to **edit every shortcut and make your own**. |
| **0.3.3 - 0.3.6** | 21 Dec | MackDex follows the device live (app installs, dark mode, language, midnight). Tested on a Samsung Galaxy S24: desktop mode holds landscape, keeps gesture navigation on phones, taskbars make room for apps. Crash fixes from stress tests. |
| **0.3.7** | 22 Dec | The big **terminal** release: zsh with `jq` and `less`, `sudo` / `mdx` for shell-level commands behind a **password**, **MackShell** (a shell-level window), **Oh My Zsh** on request, and the **Termux link** (`tx`, `tx -i`, `tx --put/--get`). The terminal guide, [TERMINAL.md](TERMINAL.md). |
| **0.3.9** | 22 Dec | The desktop menu opens from every mouse right-click path, left press-and-hold and the Menu key. The Network and SIM card widget is retired (the round gauge stays). A **Custom interface size** slider (50-200%). Support and welcome pages come first. |
| **0.3.8** | 22 Dec | **Dock marks**: a dot for an app open in the background and a bar for the one in front. Passwords show one `*` per key. `tx` forwards your typing and tab-completes Termux files. The optional **Termux bridge** (`mdx` in Termux, approved with the password in a MackDex terminal). zsh, `jq` and `less` also built for 32-bit ARM and x86_64. A security and stability pass over the whole code. |

## Where it is going

See [ROADMAP.md](../ROADMAP.md). Ideas and bug reports are welcome on
[Discord](https://discord.gg/8YBNjNqHh2) or as [issues](https://github.com/mayank-sarathe/MackDex/issues/new/choose).
