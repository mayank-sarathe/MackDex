# Changelog

## Unreleased

## 0.3.12 (2026-12-26)

- New: the Donate button inside MackDex (Support page and About) now opens GitHub Sponsors. It is always optional and never unlocks anything.
- New: the README and the repository's Sponsor button now list both GitHub Sponsors and the Razorpay UPI/card link, and the README has an About the developer card.

## 0.3.11 (2026-12-25)

- Fixed: the list dialogs on the settings pages (Interface size, Buttons for floating windows and the like) now take the corner shape of the active layout, like the other dialogs: 14dp on macOS, 8dp on Windows 11, square on Windows 10, 28dp on ChromeOS. They used to stay rounded on every layout.
- New: every dialog now has a thin one-pixel outline in the layout's outline colour, with the layout's corner shape. It is drawn by one shared dialog builder (MackDialogBuilder) and the dialog theme, so new dialogs get it without extra code.
- Fixed: turning "Traffic-light window buttons" on or off now redraws the macOS bar at once, instead of after the next layout change.
- Fixed: macOS Launchpad now closes with Esc, with Back, and with a tap on its empty backdrop, as well as with its dock icon. Taps on apps, the search field and page swipes work as before.

## 0.3.10 (2026-12-25)

- Changed: the companion **Mack Web Browser 2.0.3** (`io.github.mackweb.browser`, versionCode 20300) fixes the Google Meet crash loop (Meet asked for on-device speech recognition that Android WebView lacks, so its page was killed every couple of seconds and a Meet link handed over by MackDex looked swallowed). The fix lives in the browser, not here: MackDex only routes the link, and this release was checked against it (Meet, Zoom, Teams, Discord, Zoho Meeting, Webex and Jitsi links all open in Mack, none taken over by another app).
- Changed: the standalone browser is now **Mack Web Browser** (`io.github.mackweb.browser`, repository Mack-Web-Browser). Work Mode, meeting links and the screen-frame service (`FrameService`, still certificate-checked) now target that package. The switch reads "Let Mack share the screen". The IPC names stay in MackDex's namespace (`io.github.mackdex.extra.LAYOUT`, `io.github.mackdex.permission.SCREEN_FRAMES`). The old `io.github.mackdex.browser` is no longer trusted or launched.
- Fixed: the tray's Bluetooth icon looked greyed out whenever Bluetooth was on but no headset or device was connected. It is now drawn at full strength whenever Bluetooth is on (it is hidden when off).
- Changed: dialogs now follow the active desktop layout (rounded for macOS, slightly rounded for Windows 11, square for Windows 10, very round for ChromeOS) on Settings, Helper, Termux and Terminal; the terminal header and menu use the same card colours and hairline as the settings cards instead of their own blue-grey. Pages that scroll no longer ignore Tab or arrow-key focus after they have opened.
- Fixed: MackDex pages (Termux, Helper, Settings pages built on the shared page kit) always open scrolled to the top and keep their place when the Termux page refreshes its cards, instead of jumping to whichever button took focus first.
- Removed: the embedded Work Mode Browser (a tabbed WebView browser with a blocker, userscripts and screen-share shim, never released). Work Mode now lives in the separate **Mack Web Browser** app; MackDex keeps only the routing, the "get it" card and the screen-frame service.
- Fixed: the screen-frame service could not be bound by Mack Web Browser (the caller check ran where Android reports the system server). The signature permission still keeps other apps out, and every message is checked by the sender's package and certificate.
- Added: **Work Mode now prefers the standalone Mack Web Browser** (`io.github.mackweb.browser`, a separate app and repository). From the Work Mode entry, Settings > Work Mode and the desktop right-click menu: if it is installed and signed with MackDex's own certificate, Work Mode and meeting links go straight to it through an explicit intent. If it is missing, a card (drawn for the current layout) explains how to get it; its download button is wired to one constant, `WorkMode.BROWSER_DOWNLOAD_URL`, which is empty for now (no address is invented). An impostor package with the same name but another key is refused. 
- Added: a signature-gated screen-frame service for Mack Web Browser (`FrameService`, permission `io.github.mackdex.permission.SCREEN_FRAMES` with `protectionLevel="signature"`, caller checked by package and certificate, plus an off-by-default switch in Settings > Work Mode). Contract: docs/BROWSER_IPC.md.
- Fixed: on the macOS Launchpad the mouse wheel and trackpad scroll did nothing. Each notch now turns one page, up or left going back.
- Changed: the tray's Wi-Fi icon shows live signal bars, off, not joined, and joined-without-internet; the sound icon shows the volume tier; the Bluetooth icon is dimmer when nothing is connected. They update from system callbacks, with no polling.
- Fixed: the dock now shows a bar under the app in front and a dot for the others, for MackDex's own windows too (Settings, Support, Work Mode, Terminal); clicking the icon toggles minimise and restore the same way every time. Before, the first task in the list decided which app was "current", so the wrong icon (or none) got the bar.
- Fixed: on the Windows 11 and ChromeOS layouts the list of running apps scrolls when it is longer than the strip, and the app you just opened could sit off the edge. The list now scrolls to the app in front.
- Fixed: Work Mode's button row stacks vertically in a narrow window instead of squeezing "Cancel" into single letters; the Termux page keeps its title; the "Open this meeting?" link survives a resize or a toggle to floating.
- Changed: Brave, Chrome and Edge were all tested with Google Meet in Desktop site mode on the tablet; each blocks Present. WORK.md has the table and the options that do work.

- Changed: the Work Mode page and WORK.md now say plainly that Android browsers cannot share the screen (tested live with Google Meet in Brave), instead of promising it.

- Added: Work Mode Meetings also takes Zoho Meeting, Webex, Jitsi Meet, GoTo Meeting, Whereby, BlueJeans and Slack huddle links (nothing else on those sites), and appears in the Launchpad and app lists (it was hidden because it shares MackDex's package).
- Added: "Check Desktop site" in Work Mode Meetings. It asks the browser, through a one-time page served on this device only, whether it presents the laptop version of sites, and reports the answer. It does not and cannot change the browser's setting (Android keeps that inside the browser).

- Added: **Work Mode Meetings** is now its own app (blue camera icon, launcher entry, desktop right-click menu, its own dock/taskbar entry that disappears when closed). It offers to open meeting links (Google Meet, Teams, Zoom, Discord invites only; never general web links) with an "Open in Work Mode (Browser)" sheet drawn in the active layout, and always sends them to the default browser, never to an installed meeting app. A tick box skips the question. Malformed links, non-meeting links and a missing browser are handled with a message instead of a crash.

- Removed: the macOS dock's hover magnification and launch bounce (and their setting). The dock now behaves like the Windows 11, Windows 10 and ChromeOS taskbars: fixed icons, a name label under the pointer, nothing that moves.

- Fixed: on the macOS layout, minimizing, restoring or opening an app could leave the dock icons piled on top of each other for a moment. The dock slid away and back and was measured at the wrong width in between. The macOS dock now stays in place. (Checked on the tablet by screen recording a minimize and restore from the dock icon: no overlap in any frame.)

- Changed: the macOS dock's icon magnification and launch bounce are now off by default (stability first; they can be switched on in Settings, Appearance, Dock effects). The dock no longer lifts to make room for them.
- Fixed: the small list of an app's windows (shown when an app has several) could stay on the screen for good, for example two "Wi-Fi" lines for Settings. It now closes when you click elsewhere, when another window comes to the front, when the dock rebuilds, or after six seconds.

- Changed: the Meetings, Termux link and MackDex Helper pages are redrawn in the design of the layout in use (macOS, Windows 11, Windows 10 or ChromeOS), like Settings and Account: large title, rounded cards, tiles with status marks, layout-style buttons. Meetings has a join card, a list of services and a get-ready section with a live camera and microphone check.
- Fixed: after an app opened or closed, the swollen dock icons could be left drawn at their old places, overlapping the new icons. The magnifier now starts again from the real icons whenever the dock changes.

- New: Meetings window (desktop menu, Meetings). Opens a pasted meeting link or Google Meet, Teams, Zoom or Discord on the web in the browser, allows camera and microphone for the default browser through the helper, and lists tips for Desktop site and screen sharing. Guide: docs/WORK.md.
- Fixed: the Wi-Fi icon in the bar looked greyed out while connected, because Android hides the network id from apps without location access. It now asks the connection itself.

## 0.3.9 (2026-12-22)

- Fixed: the desktop menu (wallpaper, display, Add widget, Remove all widgets, Terminal, MackDex Settings) now opens from a mouse right-click wherever the mouse reports it (as a touch with the secondary button, or only as a button-press event), from a press-and-hold with the left button, and from the Menu key or Shift+F10. A click on the desktop closes it again.
- Removed: the rectangular Network and SIM widget (it is gone from Add widget and removed from desktops that had it). The round network gauge stays.
- New: Settings, Appearance, Interface size has a Custom choice with a slider from 50% to 200% that scales the bar, dock, taskbar, menus, panels, widgets and text together.
- The welcome and Support pages now come before the layout question on first run, and say how to help.

- Docs: every screenshot retaken on the tablet (desktops with widgets, menus, quick settings, settings pages, Support and About, terminal, Termux setup, the new bridge prompt). New: docs/FAQ.md, docs/RELEASES.md (history from 0.1.0), README sections for widgets, dock marks, the terminal packages, Support and a short FAQ, and a terminal step in the install guide.

## 0.3.8 (2026-12-22)

- Dock (macOS and ChromeOS): an app that is open in the background now has a small dot, and the app in front has a short bar, like the Zorin OS dock. Before, both looked the same. Terminal windows now count under the Terminal icon (dot or bar, and the number of windows), where before they were not marked at all.
- The password typed in the terminal now shows one `*` per key, with a working Backspace, instead of nothing. The Termux window and `mdx passwd` do the same.
- `tx` now passes what you type, or pipe in, to the command (`echo hi | tx cat`, `tx sh -c 'read x; echo $x'`); `tx -n` sends nothing. Tab completion for `tx`: its options, Termux's programs, and file names in Termux.
- New, off by default: `tx --bridge on|off|status`. It installs an `mdx` command in Termux; running `mdx <command>` there opens a MackDex terminal that shows the command and asks for the password right there like `sudo` (or run `mdx approve` in any MackDex terminal), and only then runs the command at shell level and sends the output back. Every command is approved on its own; everything is in `mdx log bridge`.
- Fixes from a full read of the code: tray Bluetooth icon setting on Windows/ChromeOS layouts, dock running-app marks could stay stale after quick switches, the Quick Settings desktop toggle could stop half-way, a crash closing the Files shelf early, copies marked sensitive by password managers are no longer kept in clipboard history, the password and bridge secret are no longer in Android backups, a harmless typed line no longer lets a script slip a dangerous command past the password for 6 seconds, `tx --bridgeX on` no longer skips the password, more dangerous command forms are recognised (`rm -v -r`, `settings --user 0 put`, `KEYCODE_POWER`, `content delete`, ...), removing Termux access now really switches `allow-external-apps` off, and a few crash guards.
- Audit leftovers: the permission-intro and the creator-welcome no longer share one "shown" flag, three more messages moved to strings.xml, and MackShell's line check now sees through quotes, globs, variables and attempts to switch it off.
- zsh, `jq` and `less` also for 32-bit ARM and x86_64 (compiled, load-checked, not yet run on real hardware); a non-arm64 phone tests zsh once per version and falls back to `sh`.

## 0.3.7 (2026-12-22)

- Fixed: two quick `tx`, `sudo` or `mdx` calls in a row inside a pipeline or `$(...)` (for example `for i in 1 2 3; do tx ... | wc -c; done`) failed from the second call on, with no output and exit code 143. They shared one status file. Each call has its own now. Found by the stability test of this release; the same flaw was in 0.3.6's `sudo`/`mdx`.
- The Termux page now checks the connection once when it opens, so a working set-up shows every step ticked instead of a question mark.
- New: `docs/TERMINAL.md` explains the terminal, shell-level `sudo`/`mdx`, the Termux link, Oh My Zsh and a comparison with Termux + Shizuku + rish; the README and screenshots are updated.

- New: a folder shared with Termux, for moving files without storage permissions. `tx --put FILE [NAME]` sends a file to ~/mackdex-exchange in Termux, `tx --get NAME [DEST]` brings one back, `tx --ls` lists it. The bytes travel over the same one-use loopback connection as `tx`. Only files inside MackDex's own folders can be sent or received, MackDex's secrets (debug key, audit log, shell history) are refused, an existing file or a shell start-up file is never overwritten, and names are restricted. Every transfer is in `mdx log tx`.

- New: `jq` and `less` come with the terminal on arm64 phones (about 1 MB more in the app, built from the unmodified upstream source with the Android NDK; the recipe is in tools/terminal-tools). Long output opens in `less` (the PAGER), JSON can be read and filtered with `jq`. The zsh plugins (autosuggestions, syntax highlighting) were already one tap away in Terminal menu, Oh My Zsh, Add plugins; they are switched on automatically once installed.

- Fixed: turning the desktop tile (Control Center) off and on again could say "Pair MackDex with Wireless debugging" although the helper was running. It happened whenever MackDex had been restarted by Android in between: the tile asked the helper's state on the main thread, where a fresh process only has an empty "no" to give. The tile (and the system toggles, and the dock's keep-landscape and keep-clear checks) now ask for a real answer off the main thread, and look for Wireless debugging if needed. The same bug is in 0.3.6.

- New: `tx <command>` in MackDex's terminal runs a command in Termux and shows its output live, with the exit code kept and Ctrl+C stopping the command inside Termux too (`tx pkg update`, `tx python script.py`, `tx git log`). `tx --setup` or Terminal menu, Termux opens a setup page that checks four steps: Termux installed, MackDex allowed to run commands in it (MackDex grants this itself through its helper, like `adb shell pm grant`), Termux set to accept other apps (switched on for you where Termux can be edited from outside, otherwise one line to paste in Termux), and a test run. MackDex does not bundle Termux and sends nothing off the phone: the output comes back through a one-use loopback connection guarded by a random code, and each `tx` use is written to the shell-level log (`mdx log tx`). Use the GitHub or F-Droid build of Termux, not the old Google Play one.
- New: a full Termux shell in a MackDex tab. `tx -i` (or Terminal menu, New Termux window, or the setup page) opens a real Termux session on a pseudo-terminal of its own: colours, Ctrl+C, resizing and full-screen programs such as nano work, and closing the window stops everything it started. Opening it asks for your MackDex password, typed in the terminal itself and hidden, like MackShell and `sudo`.
- New: password for sensitive `tx` commands, in the same style as `sudo`. Deleting or overwriting in bulk (`rm -rf`, `dd`, `pkg uninstall`, `termux-reset`, killing everything) asks every time; installing or changing software, fetch-and-run, phone-reaching `termux-*` tools, shell start-up files and the Android tools (`pm`, `am`, `settings`) ask once and then stay open for five minutes. Everything else runs without a prompt. The check looks at the whole line with quotes ignored, so `bash -c '...'` does not hide a command, and the server enforces it, not the terminal. Denied, bad-password and allowed attempts are all in `mdx log tx`.
- New on the Termux page: one "Set up" button (allow MackDex, switch on Termux's setting where possible, test), "Open Termux window", and "Remove access", which takes the permission and the allow-external-apps line away again. The page also refreshes by itself when the helper starts or the permission changes.

- Oh My Zsh, on request: Terminal menu, Oh My Zsh, Download and install. It fetches the project's archive from github.com over HTTPS (the phone has no git), unpacks it itself (no entry can land outside its folder), and new windows load it with the default robbyrussell theme. Set ZSH_THEME or plugins=(...) in ~/.zshrc.local; the same menu entry removes it. Nothing is downloaded unless you tap Download.

- The password is now typed in the terminal itself, hidden, exactly like Linux: `[sudo] password for ...:` for `sudo`, `[mackshell] password for ...:` when MackShell opens, and the same prompt inside MackShell for risky lines. Three tries, "Sorry, try again.", then a lockout. No dialog any more. First use asks you to create the password in the terminal; `mdx passwd` changes it.

- Shell-level commands now ask for a password, the way `sudo` does on Linux, instead of a Yes button. You create the MackShell password the first time (6+ characters, stored only as a salted PBKDF2 hash, not your screen lock). Wrong answers are slowed down and locked out (30 s after three misses, then longer). Opening MackShell and every `sudo` use it; harmless commands then run without asking for five minutes, dangerous ones ask every time.
- MackShell now runs zsh (where the phone can) with a hook that checks every command line before it runs: `/system/bin/settings put ...`, `sh -c "..."` and `xargs reboot` are caught as well, not only the plain command names. Where zsh is not available it falls back to the wrapper programs.

- MackShell now asks per command, not only when the window opens: in front of `reboot`, `svc`, `pm`, `cmd`, `settings`, `setprop`, `wm`, `sm`, `input`, `am`, `dd`, `rm`, `stop`, `start`, `killall`, `pkill` it puts a small wrapper that asks MackDex the same question `sudo` asks. Harmless uses (`pm list packages`) pass without a prompt inside the five-minute window; risky ones (`settings put`, `reboot`, `rm -r`, `pm uninstall`...) ask every time and are logged. A full path such as /system/bin/reboot goes round the wrapper, as `sudo -i` trusts you in Linux.
- `sudo` and `mdx` also work in the fallback `sh` terminal (phones that cannot run the bundled zsh).
- `mdx log` shows the newest 30 lines; `-n N`, `-a`, or a word (`denied`, `run`, `exit`) narrow it, and the last line says how many matched. The danger check now ignores quotes, so `svc 'power' reboot` is caught too.

- New: `sudo <command>` and `mdx <command>` in the normal terminal run one command at shell level, like sudo on Linux. Without them the terminal has only MackDex's own permissions. Each command is shown to you first and needs your confirmation (the device lock when you have one); a confirmation lasts five minutes. Commands that power off, restart, wipe, remove apps or change settings ask again every time. `sudo -k` forgets the confirmation, `sudo -i` opens MackShell, `mdx log` shows what ran. Output arrives line by line, the exit code is kept, and Ctrl+C stops the command on the device too. Another app cannot use it: each window has its own secret token.

- New: MackShell, a terminal window that runs as the shell user (like `adb shell`, with a real pseudo-terminal: colours, Ctrl+C, resizing) through MackDex's own adb client. Open it from the terminal menu. It is a separate window that other apps cannot start.
- A "sudo" gate in front of it: the window opens only after the person confirms (the device's own lock screen when there is one, a plain confirmation when not), the confirmation lasts five minutes, every open, close and refusal is written to a log shown in the menu ("Shell-level log"), and `reboot`, `poweroff`, `shutdown`, `halt` and `svc power reboot` ask you to repeat them with `command` so a typo cannot restart the device.

## 0.3.6 (2026-12-21)

- Fixed a crash found by a stress test on the tablet: switching the accessibility service off while a navigation change had queued a rebuild of the dock threw a BadTokenException. The rebuild is now skipped and MackDex recovers (checked by repeating the change three times).

## 0.3.5 (2026-12-21)

- Tested on the S24 in landscape: the ChromeOS and Windows 11 taskbars, which keep the apps in the middle, now make room for at least four apps by hiding tray items first, and a list that has to scroll shows whole icons instead of a half one at the edge.
- The landscape hold also comes back after MackDex is updated or restarted while desktop mode is on, and when One UI sets the screen upright again without touching auto-rotate.

## 0.3.4 (2026-12-21)

- Found in stress tests on the S24: turning desktop mode on and off quickly could leave auto-rotate off afterwards (a second switch started before the first had finished); switches now queue one after the other. Samsung also turns auto-rotate back on whenever an app opens, which let the screen swing back to portrait; desktop mode now puts the landscape hold back at once (unless you changed rotation yourself in the control panel).
- Desktop mode holds the screen in landscape (a new switch, on by default, in Dock settings): auto-rotate is turned off and the screen turned to landscape when desktop mode starts, even on a phone, and your own rotation setting comes back when it ends or if MackDex is uninstalled.
- On a phone, desktop mode keeps gesture navigation instead of switching to the three buttons, so no system buttons appear at the side in landscape; the dock stays pinned since no strip is reserved for it. Tablets are unchanged.
- Tested on a Samsung Galaxy S24 (One UI, Android 17), phone screen:
  - The notification shade and quick settings no longer close the moment they open (One UI reports them as a window of its own launcher, which MackDex took for the stock home screen coming back).
  - Desktop mode now remembers the exact navigation-bar overlay in use and puts that one back, so other makers' gesture styles are restored as they were.
  - Window pictures in Task View: the helper now also looks for them where Android 17 keeps them; where a system gives none, the check says so instead of failing.
  - The first-run Phone preset keeps the clock, Wi-Fi and volume in the tray (the bar still drops what does not fit), the Quick Settings tile says Phone instead of Tablet on a phone, and the wording says device instead of tablet.

## 0.3.3 (2026-12-21)

- **More of MackDex follows the device live.**
  - The clipboard's Pinned files and Screen captures now update while the panel is open: a new screenshot or download appears within a second, a deleted file disappears, and pinned files that no longer exist are dropped. With file access off, the hint is a button that opens the setting.
  - Installing, updating, removing an app, or switching a work profile on or off refreshes the launcher, Start menu, Spotlight and dock by itself.
  - Dark or light mode and a language change redraw every panel; turning or resizing the screen closes open panels instead of leaving them half off screen.
  - The control panel's volume and brightness sliders follow the hardware keys and other apps. The notification centre date, month and events move on at midnight.
  - The Windows 10 Start weather tile shows the temperature now (not the next hour) and refreshes itself, the clock tile follows the 24-hour setting, and the calendar widget updates daily and uses the device's first day of the week and language. The Windows taskbar date follows the device's date style.
  - Spotlight's Settings results are translatable, skip pages this device does not have, and show the state of Wi-Fi, Bluetooth, Airplane mode and Battery (for example "Wi-Fi, On"). Task View follows windows opening and closing while it is open. The Windows tray Wi-Fi icon is dimmed when Wi-Fi is on but not connected, and its description gives the signal strength.
  - Clipboard panel: Clear history now also empties Screen captures and Suggested files (only new ones appear afterwards). Every file has a visible pin button to pin or unpin it, "Pin a file…" picks any file (including Google Drive), and the apps you add to Favorites show in the Pinned card and can be removed with a long press. Pinned files, favourites and captures update on their own while the panel is open.
  - Turning the desktop on and off is sturdier: if the system connects the dock service again without stopping it, the first set of bars and panels is cleared instead of being left on screen, and the dock magnifier window is always removed. MackDex's panels close when the system control centre or notification shade opens, instead of sitting on top of it. The menu bar, shelf and widget dates follow the device's language and date order, and the Dark style toggle follows the system's dark mode setting.
  - Before anything is pinned, the Start menus suggest the apps that do everyday jobs (phone, browser, camera, messages, mail, photos, maps, music, calendar) instead of the first apps alphabetically.

## 0.3.2 (2026-12-21)

- **Keyboard shortcuts that work on HyperOS.** HyperOS reads the Windows/Cmd key before MackDex can, so Win alone opened its deck and Win+A opened its control centre and took a screenshot. Every Windows/Cmd shortcut now also works as **Ctrl+Alt plus the same key** (Ctrl+Alt+D desktop, +E files, +L lock, +A control panel, +N notifications, +V clipboard, +S search, +. emoji, +I settings, +H/M minimise, +Q/W close, +arrows to snap windows), and **Ctrl+Esc** opens the menu, which HyperOS leaves alone. Alt+F4 closes the window in every layout.
- **Edit every keyboard shortcut, and make new ones.** In Settings, Keyboard, each built-in shortcut (apps menu, lock, settings, pin dock, quick settings, split screen, music, browser, assistant, terminal, recorder, new window, recents, Right Ctrl back) now shows its keys and has an **edit button** before its on/off switch: press the keys you want instead, or "Use default". **Custom shortcuts** at the top is for shortcuts that are not in the list: switch to the macOS, Windows 11, Windows 10 or ChromeOS layout, switch to the next layout, open any app, or do any desktop job (desktop, files, lock, control panel, clipboard, snap windows and more).
- Letting go of a modifier key after using it in a shortcut (Right Ctrl+C, Win+D) no longer also runs that key's single-key action (Back, open the menu).
- Win+arrow on the desktop with no window in front no longer says it needs advanced permissions.

## 0.3.1 (2026-12-21)

- **Fixed: panels too large while casting.** 0.3.0 made the whole interface 25% larger while a TV was connected, which made the control centre, clipboard and other panels look oversized on the tablet. That is removed: the interface keeps its normal size when you cast. Cast screens are still ignored for apps and the dock.

## 0.3.0 (2026-12-21)

- **ChromeOS shelf: one button for the clipboard.** The separate files button beside the status area opened the same panel of pinned files as the clipboard button, so it is gone; the clipboard button stays and still shows pinned files, suggestions and screen captures. The shelf and the Windows 11 taskbar are now fully opaque, so nothing shows through them.
- Opening the notifications or quick settings panel now closes the clipboard panel first, so two panels are never open at once.
- **Casting to a TV.** A Miracast or other Wi-Fi cast screen only repeats the tablet's picture and cannot run apps, so MackDex no longer treats it as a second screen to put apps and the dock on ("Prefer secondary displays" used to try). While one is connected, the interface is made 25% larger in Automatic mode, because the TV shows it smaller and from further away, and it goes back when the cast ends. Tested with a Xiaomi TV: connecting and disconnecting rebuilt the bars within a second, with no crash.

## 0.2.9 (2026-12-20)

- **MackDex now fits the screen it is on.** The top bar, dock, taskbar, menus, panels and window buttons are drawn at a size worked out from the display's short side: about 0.7 to 0.8 times on a phone, normal on a tablet (checked on a 2560x1600 tablet and a simulated 4K display), and larger on a TV or monitor (up to 1.8 times, a little more for a very big screen watched from a distance). It follows a display being plugged in, unplugged or changing resolution, rebuilding by itself when the scale changes; turning the screen does not change it. Settings, Appearance, **Interface size** lets you choose another size (Smallest to Largest) instead of Automatic.
- **Bars that do not overflow.** On a narrow screen the top bar and the taskbar hide their least important items (network speed, SIM, small status icons, search box, menus) until the rest fits, and bring them back when there is room. The apps in the middle of the shelf and taskbars no longer run under the buttons on either side; the list scrolls.
- "Check everything" now explains what to do on Realme, OPPO and OnePlus phones, which refuse to grant MackDex the secure-settings permission until "Disable permission monitoring" (or "USB debugging (Security settings)") is on in Developer options. The install guide has a section for them.

## 0.2.8 (2026-12-20)

- **Pairing on Android 12 and older.** The Pairing button wrongly said "Notifications are off for MackDex" on phones before Android 13 (found on a Realme 7 Pro), because those versions have no notification permission to check. It now asks Android whether notifications are really on, and if not, offers a button that opens the notification settings and says this is not the same as Notification access.

## 0.2.7 (2026-12-20)

- **The dock service comes back by itself.** If it is switched off while desktop mode is on (for example from Settings in a floating window), MackDex now notices within a few seconds and switches it on again, instead of leaving a bare wallpaper. Switching desktop mode off from the tile is not affected.
- **Tile goes to the front.** After you add the "MackDex desktop" tile it is moved to the first screen of Control Center (through the helper, since apps may not read that setting on every system). It happens once.
- **First-run dialogs one at a time:** dock layout, then the Control Center tile, then permissions. They used to stack on top of each other.
- **Uninstall leaves nothing behind.** The helper now also deletes its log and pid file in /data/local/tmp after MackDex is removed.
- A leaked receiver in the dock service is fixed.
- Also checked and found fine: the stock Recents screen and a service restart while desktop mode is on (bar and dock stay), screen rotation in all four directions, three uninstall/reinstall cycles in a row (one paired entry, no leftovers), and the ChromeOS shelf (no empty square).
- Tested on a Redmi Pad Pro 5G (HyperOS 3, Android 16): install by hand and from a computer, wrong pairing code, denied notification permission, Wi-Fi off with helper restart, helper killed, app force-stopped, service switched off, rapid tile taps, uninstall while desktop mode is on.

## 0.2.6 (2026-12-20)

- **Navigation style is put back.** Desktop mode switches to button navigation to keep room for the dock. Switching it off from the Control Center tile now checks that your gestures (or buttons) really came back and writes them again if Xiaomi overwrote them. Uninstalling MackDex while desktop mode is on also restores them: the helper does it a few seconds after the app is gone. Your original setting is saved once, so a switch that did not restore cannot replace it with the changed value.
- **No more duplicate "mackdex@tablet" entries** under Wireless debugging, Paired devices. Every install has its own key, so every reinstall left another entry. MackDex now removes its own older entries when the helper starts (and after pairing). It only removes entries named mackdex@..., never the key it is using, and checks that each removal worked. The key itself stays in the app's private storage; it is deliberately not saved anywhere that survives an uninstall, because anyone who got hold of it would have shell access to the device.
- **Computer start fixed.** The Helper page showed two commands, which was not enough: without `adb tcpip 5555` MackDex has no way to reach the debug daemon. It now shows three and says to tap Allow if Android asks.
- Leaks and races fixed in the pairing and adb code: two threads could create two different adb keys at once, the TLS certificate was re-signed for every command, a second reply to the pairing notification could start a second pairing, and the discovered port was shared between threads unsafely.
- New default profile photo and About photo.

## 0.2.5 (2026-12-20)

- **New MackDex Helper page** (Settings, Advanced, MackDex Helper; also opens from Advanced access). It shows whether the helper is running (version and how it was started) and has the two ways to start it: via Wireless debugging on the device itself (Step-by-step guide, Pairing, Start, with a Starter window that shows what happens) or from a computer (View command). It replaces the old pairing screen. "Check everything" is on it.

- The "Before you start" text now says where "Allow restricted settings" is on Xiaomi.
- New install guide: docs/INSTALL.md, written from a clean install of 0.2.4 from GitHub.

## 0.2.4 (2026-12-20)

- **First-run welcome dialog.** Before the permission list, MackDex now explains what it asks for and why, has an "Open app settings" button for Android's "Allow restricted settings" step (needed after installing from a downloaded file), and asks to allow notifications up front.
- **Setting up Advanced access by notification works on a fresh install.** The button asked for notification permission and opened Developer options in the same moment, so the permission prompt was hidden and no code box ever appeared. It now asks first and opens Developer options only after.
- **Typing the pairing code in the notification no longer crashes MackDex.** Pairing, connecting and starting the helper took longer than Android lets a broadcast run, so Android stopped MackDex (ANR) in the middle of pairing and the stock launcher came back.

## 0.2.3 (2026-12-20)

- **App icons are kept between opens of the app drawer.** Opening Launchpad rebuilt every icon, and the memory peak after repeated opens was about 265 MB; with the cache it is about 170 MB. An app that is updated shows its new icon.

- **The helper now also opens the desktop when the device's own launcher is in front shortly after MackDex restarts.** After repeated kills Android waits longer and longer (11 seconds, 44, 3 minutes, 12 minutes, 47 minutes in the log) before restarting the dock service, and in that time nothing inside the app noticed the stock launcher showing. For a minute after each start the helper looks, and opens the desktop if the stock launcher stays in front for two checks (about 8 seconds). The log line at start now says what the app found in front.

- **Battery percentage in every layout**, beside the battery icon as on macOS (Windows 11, Windows 10 and ChromeOS showed only the icon). The "Display battery level" switch under Dock elements is on by default now and still turns it off.
- **Clipboard Private mode** now does what it says: with it on the panel shrinks to the Private mode switch and Settings, nothing is read from the clipboard or remembered (text or pictures), and the clipboard button in the bar is dimmed. Turning it off brings the history back.
- **Clear history works**: it removes the history and the pictures stored for it, empties the clipboard, and tells you how many entries went and how many pinned or starred ones stayed.
- **Clipboard Settings** are the clipboard's own now (not MackDex's): remember pictures, whether Clear history keeps pinned and starred entries, and the history size (20, 40, 80 or 150).
- Internal: the power menu (`PowerMenu`) the Alt-key shortcuts (`AltShortcuts`) and the app and dock icon menus (`AppContextMenus`, about 330 lines) and the Windows 11, Windows 10 and ChromeOS launchers (`LauncherMenus`, about 100 lines) the window actions (`WindowActions`: minimise, maximise, tile, close, force-quit, about 220 lines) Launchpad (`Launchpad`: pages, folders, drag and drop, about 300 lines), front-window detection (`FrontWindow`) the title bar that rides on floating windows (`FloatingTitleBar`, about 330 lines) the menu-bar, logo and green-button menus (`GlobalMenus`) the app drawer (`AppDrawer`) the taskbar's per-layout look (`TaskbarStyle`) and the top bar (`TopBar`) moved out of `DockService`. A folder that is left with one app now puts that app in the folder's place, and Launchpad reopened a second time no longer draws its pages on top of each other.
- **The network gauge's Wi-Fi bubble shows the live Wi-Fi signal** (the arcs light up with the signal strength, labelled Wi-Fi), the SIM bubble shows the live bars and 5G/4G/3G/2G type, and the Ethernet bubble is labelled LAN. The icon menus are tracked now, so a rebuild or the end of the service closes an open one instead of leaving it on screen.

## 0.2.2 (2026-12-20)

A line-by-line audit of the whole codebase; the full list of what was found, fixed and left open is in `docs/AUDIT.md`.

- **ChromeOS: the right end of the shelf redesigned** after the ChromeOS status tray, as separate rounded pills: a files button (opens the pinned files and screen captures), the notification count, the date, and one pill with the time and the state icons (clipboard, dark style, sound, Bluetooth, Wi-Fi, battery). The time pill opens the control panel; the count and date pills open the notifications.
- Internal: the ChromeOS status pills (`ShelfStatus`) and the taskbar weather button (`TaskbarWeather`) moved out of `DockService`.
- **Clipboard history rebuilt** for all four layouts, after the Linux clipboard managers: a search box, every entry with edit (text), pin, copy, star and delete, pinned entries kept at the top, starred entries kept when you press Clear history, a Private mode switch that stops anything new being remembered, and Settings. It now remembers **pictures** as well as text: a picture you copy appears as a thumbnail (stored scaled down, once, however often it is copied) and tapping it puts it back on the clipboard for any app to paste. The older text-only history carries over.
- **Pinned files and Screen captures**, after the ChromeOS tray: a Pinned files card (press and hold a suggested file to pin it, and a pinned one to unpin it; the Drive and Docs apps show under the hint when installed) with Suggested files from your recent files folded under it, and a Screen captures card with your latest screenshots and snips. They sit under the clipboard history in every layout, and on ChromeOS a files button beside the status area opens them on their own. The first time, MackDex asks its helper for the file access it needs.
- **Network gauge units follow the speed**: bytes, KB/s, MB/s, GB/s or TB/s, chosen from the size of the number (206 B/s, 68.9 KB/s, 2.01 MB/s), in the big number and in the upload and peak figures. The ring still fills on a scale from a trickle to a gigabit. The gauge's design is unchanged.
- **The gauge's link bubble follows the connection**: the Wi-Fi symbol on Wi-Fi, a mobile-data symbol on the SIM, an Ethernet symbol on Ethernet, the crossed Wi-Fi when offline, an aeroplane in airplane mode.
- **Windows 11: small or large search.** Press and hold, or right-click, the search box (or the small search icon) and choose Small search (icon only) or Large search box.
- **One card per notification.** The older heads-up card and the layout's banner were both drawn for every notification; only the banner shows now (the older card is used only when banners are switched off), a notification posted again with nothing new is not shown twice within four seconds, and the banner wears the desktop in use: glass on macOS, acrylic on Windows 11, flat with an accent edge on Windows 10, round on ChromeOS.
- The taskbar weather refresh was checked on the tablet with a short timer: it now fires on schedule and keeps firing (it is every 15 minutes in the release).
- **Bluetooth icon only while Bluetooth is on**, in all four layouts: it is hidden until the bar knows, and checked again every second, so an icon can no longer linger after Bluetooth is switched off.
- **Windows 11: the launcher group is centred.** The heart, Start, search and the running apps now sit in the middle of the taskbar as a group; before, only the apps were centred and the group sat left of the middle.
- **New desktop widget, Network gauge**: a round speedometer after the network dashboards, with a ring that fills with the download speed, the speed in Mbps in the middle over a one-minute graph, upload and peak underneath, and a bubble each for the link (Wi-Fi, mobile, offline, airplane) and the SIM (signal and type). It turns amber with no internet and red offline, and dims while nothing moves. Its colours and corners follow the desktop in use.
- **Widgets scale to any size.** Every built-in widget is laid out in a box and scaled to the size it is given, so text, graphs and spacing keep their proportions when a widget is made bigger or smaller, and nothing is cut off. Widget corners follow the layout: soft on macOS, medium on Windows 11, nearly square on Windows 10, round on ChromeOS.
- Internal: `DockService` split into smaller parts (`TrayStatus`, `ShellMenus`, `NotificationBanner`, `ShortcutRouter`, `NetworkStatus`) and its dead quick-settings panel removed; see `docs/AUDIT.md`.
- **Gemini button removed** from the macOS menu bar and from the Windows 11 and Windows 10 taskbars (ChromeOS already had the support heart in that place). The assistant is still on Ctrl+Alt+G and Win+C.
- **Network and SIM widget.** A new desktop widget (long-press the desktop, Add widget, Network and SIM) shows live download and upload speed with a one-minute graph, how the device is connected (Wi-Fi with its name, mobile data with 5G/4G, Ethernet, VPN, no connection, connected but no internet, airplane mode) and the SIM (carrier, signal bars, no SIM, SIM not ready, no service, roaming). It follows the state of the device and dims while nothing moves.
- **The speed and SIM readout beside the clock can be pinned and unpinned**, in all four layouts. Press and hold it (or right-click) and choose Unpin; pin it again from the menu on the launcher button (Windows and ChromeOS), from the logo menu (macOS), or in Settings, Appearance. It also says "Offline" with no connection and hides itself in airplane mode. Both the readout and the widget read from one shared status class, so they always agree.
- Fixed a crash right after MackDex is restarted by the system (a configuration change arriving before the dock service was connected), which delayed the desktop coming back.
- Fixed a crash on media notifications whose buttons use a picture instead of an icon resource.
- Fixed windows left behind every time the shell rebuilt itself, and a stopped dock service being kept in memory by the helper, the notification listener, the clipboard and Spotlight.
- Much less background work: the task list is no longer asked for 30 times a second during window changes, the tray and the desktop widgets stop refreshing when they cannot be seen, and the helper's watchdog no longer starts two processes every four seconds.
- The helper's watchdog never rewrites the accessibility services unless it could read them first, and backs off when the app cannot stay up.
- The weather button refreshes again (it used to load once), the bottom hot corner works, releasing Alt or Cmd picks a window in the app switcher, right-click works on dock icons, and App info, Uninstall and Freeze work from the desktop icon menu.
- A Wi-Fi password is no longer written to the log when connecting fails, and the adb key is excluded from backups.
- Number settings with an empty or invalid value fall back to their default instead of stopping the shell.
- The bottom hot corner now works under a full-width taskbar too: both corners are small squares on top of the bars instead of strips underneath them.
- Security of the debug link: the plain debug port is only used when Android reports that the debug daemon is listening on it, Wireless debugging services of other devices on the network are ignored, and a new setting (Advanced, "Keep window control when Wi-Fi is off") lets you stop MackDex from opening the debug port on the network. The README explains what the link means for security.
- Other apps can no longer make MackDex show its welcome pages or the layout chooser.

## 0.2.1 (2026-12-20)

- Fixed the desktop disappearing and the device's own home screen taking over. Root cause on HyperOS: with Autostart off for MackDex, the system refused to restart the dock service after killing the app (`Reject RestartService` in the system log), and a force-stop also removes the service from the enabled accessibility services. MackDex now recovers by itself in a few seconds, in three layers: setup switches on Autostart and the battery exemption; every process start writes the dock service back when desktop mode is on, and the service brings the desktop to the front if another launcher is showing; and the helper process, which runs outside the app, restarts MackDex when it has been gone for a few seconds, even if Autostart was switched off again.
- Fixed a leak of helper processes: a new helper was started without stopping the old one, so dozens piled up and used most of the tablet's memory, which made the system kill apps more often. There is one helper at a time now, and an older one is replaced after an update.
- Fixed: Terminal, Account and Settings had no window buttons (back, forward, minimise, maximise, close) when they filled the screen, in all four layouts. The desktop names its own window now, so MackDex's app windows are recognised at any size, and the top bar shows their own name (Terminal) instead of MackDex.
- Fixed: maximising the Terminal opened Settings, and Terminal shared a window with Settings. It has its own window now and keeps its shell when maximised, restored, resized or rotated.
- Fixed: the dock service could be switched on and still receive nothing after the app was killed, which left no window buttons and a dock that did not follow the app in front. MackDex checks this each time the desktop or Terminal comes to the front and restarts the service by itself.
- A window maximised and restored goes back to the size and place it floated at. The terminal's key row scrolls sideways in a narrow window instead of breaking its labels.
- Fixed: the device's own launcher (HyperOS home) could show through with the taskbar still on screen. While desktop mode is on, MackDex now brings its desktop back within about a second whenever the stock launcher stays in front, and the window close button never closes the desktop task.
- The terminal icon behaves like every other app icon: click to open, click again to minimise, click once more to bring it back.
- The terminal now opens **zsh 5.9** on arm64 devices (built for Android and bundled in the app, about 3 MB; see docs/ZSH.md), with completion, history, a colour prompt and aliases. Other devices keep Android's sh.

## 0.2.0 (2026-12-20)

- Fixed the desktop showing only the wallpaper with no bar or dock: Android switches the dock service off when MackDex is force-stopped (for example when apps are cleared from recents), so the desktop now turns it back on by itself when it is the home screen. Also stopped two internal receivers from leaking.
- Layouts are now named after the system they imitate: macOS, Windows 11, Windows 10 and ChromeOS. The layout switcher, Tablet Mode, Take Screenshot, Account, About, system settings, lock and power, which were only in the macOS menu, are now in the other layouts too: long-press or right-click the Start button (Windows 11 and 10) or long-press or right-click the launcher (ChromeOS, where it also has Overview), in each layout's own style.
- A real Terminal, built on the Termux terminal emulator (Apache 2.0), in a MackDex window with the usual back, forward and window buttons, a GNOME-style header (new window, title, find, and a menu with zoom, full screen, read-only, advanced, preferences, help and about), and its own icon as the first app in the dock on every layout. It runs Android's own Linux `sh` through a real pseudo-terminal, so colours, arrow keys, Ctrl combinations and full-screen programs work, with an on-screen row for Esc, Tab, Ctrl, Alt and arrows. Open it from the dock, the desktop right-click menu, or Ctrl+Alt+T. It is not Termux itself: there is no package manager, no git or curl, so Oh My Zsh will not run.
- A red heart (white app tile) button in the dock of all four layouts (before Finder on macOS, before the Start button on Windows 11, after it on Windows 10, and in place of the assistant on ChromeOS) opens the new Support tab: star on GitHub, join Discord, share, feedback, follow, and sponsorship once a link is set.
- A welcome screen opens once after setup: who made MackDex, links to star it on GitHub, join Discord and follow on Instagram and LinkedIn (and Donate once a link is set), then a short quick guide, each page fitting one screen with the creator's photo. The guide stays under Settings, Help and about.
- Settings, Help and about now opens the same About page as the Account window (About, Guide, Contact, Account tabs) instead of the old list.
- Works on standard Android, not only Xiaomi: the Xiaomi-only handling (the full-screen-gesture switch, the 89% window size correction, the setup hint about "USB debugging (Security settings)") now runs on Xiaomi, Redmi and POCO only. On Pixel, Motorola, Nothing, OnePlus, Samsung and custom ROMs MackDex uses standard Android: it switches the navigation style through the system's navbar overlay so the dock keeps its strip and restores it afterwards, lets apps be resized for freeform windows, uses the window size the system reports, and finds each maker's file manager for Finder. The Xiaomi code is unchanged for the Redmi Pad Pro.
- A fresh install starts with the profile "Mayank Sarathe" and his photo; email and social handles start empty. Everything can be changed or removed on the Account page. Updates never touch an existing profile.


- Desktop widgets: right-click a widget (mouse) to open its menu with Remove, and the desktop menu has a new Remove all widgets entry. Long-press and release still opens the menu on touch.

- Account, About and Contact pages redesigned in the look of each desktop: macOS System Settings (grouped lists, segmented tabs), Windows 11 Settings, flat Windows 10 Settings and rounded ChromeOS. They restyle themselves when you switch layout. The Discord invite is a permanent one.

- About page: Join the Discord community button under Support the project.

- Account page: tap your name in the Start menu (Windows 11/10), the round picture in the Chrome OS launcher, or choose Account... in the MackDex menu on macOS. Set a profile picture, display name, email and your GitHub, Instagram and LinkedIn handles; they stay on the device and show up in the Start menus.
- About page with the creator's name and links (GitHub, Instagram, LinkedIn), also under Settings, Help and about, and a Contact page that opens a pre-filled GitHub issue, so no email address is shown or needed.

- Windows 11 taskbar now follows the real one: a weather button at the left end (temperature and condition, or a plain Widgets button while weather is off), the MackDex M, a rounded search pill, Task View and the apps. The weather button opens a widgets board with weather, up next, the month, reminders, battery and storage.

- Three more desktop widgets for work: a focus timer (25 minutes of focus, 5 of break, keeps counting while the desktop is redrawn), a clipboard widget (tap an entry to copy it again) and a calculator.
- Long-pressing a widget now opens its menu even over a button or list row (before, the press clicked it).

- Desktop widgets in the style of the macOS gallery, for all four layouts: analog clock, world clock, calendar, up next (your calendar events), weather, battery, storage and memory, notes, reminders and now playing, next to the existing clock. The Add widget gallery shows a live preview of each. Accent colours follow the layout.
- The Home key closes the snip overlay.

- Control panel footer: the action buttons now fill the row where the clipboard button used to be.
- The desktop right-click menu closes when a panel or another menu opens. Snip also closes with Back. Task View and Mission Control show live pictures of freeform windows.

- Control panel upgrade in all four layouts: long-press (or the arrow on) the Wi-Fi and Bluetooth cards opens a page inside the panel. Wi-Fi: switch, current network, scan, join open or password networks, rejoin saved ones, forget. Bluetooth: switch, paired devices with connect, disconnect and forget, nearby scan and pairing. Pages follow the radio's state (off shows only the switch).
- The Vibrate button only shows on a device that has a vibration motor (the Redmi Pad Pro has none, so the button could never do anything).
- A Bluetooth icon that is off no longer sits in the bar in any layout; only active indicators show. The clipboard moved out of the control panel to the bar: top-right in macOS, next to the tray in Windows 11, Windows 10 and Chrome OS.

- **Shizuku removed.** MackDex no longer uses or needs Shizuku: its own built-in adb connection and helper do everything. After a restart it switches Wireless debugging back on, reconnects and restarts the helper by itself (no new pairing), and a watchdog restarts the helper within 30 seconds if it ever stops. Verified on the Redmi Pad Pro after two full reboots with the Shizuku app uninstalled.

- The helper now survives Wi-Fi changes: once connected, MackDex moves the debug daemon from Wireless debugging to plain TCP (until the next restart), restarts the helper by itself if it stops, and keeps retrying in the background after a reboot.
- Bluetooth switching and window lists go through dedicated helper calls (the framework objects carry binders that cannot be copied across processes).
- Fixed: dock menu Snap > Left and Snap > Right moved the icon instead of snapping the window (inherited from Smart Dock).
- Developer aid: a file named `selfcheck` in the app's files folder makes the next start log a PASS/FAIL line for every privileged feature.

- MackDex's own helper process for window control, so Shizuku is no longer needed: after pairing (or `adb tcpip`) MackDex starts a small helper as the shell user. It lists, resizes and closes windows, takes the window pictures used by Mission Control and Task View, and makes the Wi-Fi and Bluetooth calls. It listens on the loopback address only and answers only requests carrying a secret token. Shizuku is still used if the helper is not running. Tested on the Redmi Pad Pro: Mission Control with live pictures, and closing a window. The helper stops when the device restarts.

- Pair with Wireless debugging from inside MackDex, no computer and no Shizuku: a new setup screen (and a notification where you type the six-digit code, so the Settings dialog stays open). Includes the SPAKE2 pairing handshake (native code adapted from Shizuku, Apache-2.0), TLS login with MackDex's own key, and automatic discovery of the pairing and connect ports. Tested end to end on the Redmi Pad Pro. Android asks to pair again after a restart.

- Built-in shell access (first step of replacing Shizuku): MackDex now has its own client for the Android debug bridge and uses it before Shizuku whenever the device's adb daemon listens on TCP (`adb tcpip 5555` once after each boot). Commands such as setting the default home app, toggling system settings and granting permissions then run without Shizuku. Pairing over Wireless debugging and window control without Shizuku are not done yet.

- Desktop widgets in every layout: right-click or long-press the desktop and choose Add widget. Built-in Clock and Calendar cards, plus any widget your apps provide (Android asks once to allow MackDex to host it). Long-press a widget to drag it, or release to resize or remove it.

- Clipboard history, emoji picker and a screenshot snipping tool in all four layouts: buttons in the control panel, plus Win+V, Win+. and Win+Shift+S on Windows and ChromeOS, and Cmd+Shift+V, Cmd+Ctrl+Space and Cmd+Shift+4 on macOS. Emoji and pasted text go into the field that has focus. Android does not tell apps when something is copied, so the clipboard list picks up the current clipboard each time it opens.

- macOS Mission Control now leaves the dock uncovered: tapping the dock closes it and still opens what you tapped.

- macOS Mission Control: with several rows of windows the app names under the bottom row were cut off; the layout now leaves room for them.

- Gemini in all four layouts: a Gemini sparkle in the macOS top bar (where Siri sits), next to Task View on the Windows 11 and Windows 10 taskbars (where Copilot / Cortana sit) and next to the launcher on the ChromeOS shelf. It opens the Gemini app. Shortcuts: Win+C on Windows, Search+A on ChromeOS, Ctrl+Alt+G on macOS.
- Panels no longer overlap in any layout: Quick Settings, the notification list, Spotlight and the launcher/Start menu each close the others, including when opened with Win+A / Win+N.

- First-time desktop chooser: the first time the MackDex desktop opens on a fresh install it asks which style to use (macOS, Windows 11, Windows 10 or ChromeOS) and applies it at once. Closing it keeps macOS; people who already chose a layout are not asked. The style can still be changed any time under Appearance.

- Fixed a crash dialog ("Something went wrong ... BadTokenException") when switching MackDex desktop off from the Quick Settings tile: the desktop rebuilt itself after the system restored the navigation mode, just as the service was stopping.

- ChromeOS (Shelf): the launcher button is now the MackDex M instead of the plain circle.

- ChromeOS (Shelf), second pass: shelf icons light up under the pointer; the maximise button's snap menu (long-press or hover) uses ChromeOS wording and shortcuts (Snap window left/right, Maximise, Float on top); the overview shows its windows centred on the screen like ChromeOS.

- ChromeOS (Shelf): toast banners, the shelf app menu and the notification list use ChromeOS's rounded dark panels with a light-blue accent; the desktop menu says "Set wallpaper and style" and "Display settings".

- ChromeOS (Shelf): own launcher bubble rising from the shelf corner (search pill, "Continue where you left off" with recent apps, app grid, typing filters, arrows and Enter work); status area now also shows state icons, SIM signal and the internet speed; own overview (window pictures, close X) opened with Shift+Esc, F5 or a long-press on the launcher button; Alt+Tab switcher; shortcuts: Search key alone opens the launcher, Alt+[ and Alt+] snap left/right, Alt+= maximises, Ctrl+Shift+L locks.

- Windows 10/11: Alt+Tab app switcher in each layout's own style. Windows 11: a rounded dark panel with window pictures and a white outline on the chosen one. Windows 10: dimmed screen with flat window pictures. Alt+Tab (Shift reverses, arrows move, Esc cancels, letting go of Alt switches), or long-press the taskbar Task View button.

- macOS Mission Control redone to look like the real one: the wallpaper (slightly darkened) instead of the front app, a Spaces strip with the Desktop 1 thumbnail, and every window shown large and spread over the screen with its icon and name beneath and a close dot. New App Switcher (Window menu, Cmd+Tab or Alt+Tab with a keyboard): a translucent bar of app icons, most recent first, chosen app highlighted and named; Tab/arrows move, Q quits the chosen app, Esc cancels, letting go of Cmd switches, tapping an icon switches. Whether the system lets Cmd/Alt+Tab reach MackDex depends on the device (HyperOS may take it first).

- macOS: Mission Control of MackDex's own (Window ▸ Show All Windows, F3, Ctrl+Up): the dimmed desktop with every open window as a rounded picture with a close dot and its app name below, and a "Desktop 1" pill at the top; click a window to switch to it. Replaces HyperOS's overview on the Bar + Dock layout. Spaces are not included.

- Windows 10 and 11: a Task View of MackDex's own (Task View button, Win+Tab): every open window as a card with its live picture (through Shizuku), app icon and name, a close button and a hover outline; tap a card to switch, tap the empty area or press Esc to leave. Rounded cards on Windows 11, square on Windows 10. Virtual desktops are not included.

- Windows 10 and 11: the live download/upload speed is back in the taskbar tray, beside the SIM signal (it had been hidden in the Windows layouts).

- Windows 10 Start menu tiles: long-press a tile to resize it (small, medium, wide, large), move it earlier, move it between the "Life at a glance" and "Play and explore" groups, or unpin it; long-press an app in the list to pin it to Start. Live tiles: today's date with the next calendar event, a clock, and the weather (uses the same opt-in forecast as the notification panel). The layout is remembered.

- Windows 10: running-app marker and highlights in Windows 10 blue with square flat hover; the Start menu's menu button widens the left rail to show labels; arrow keys and Enter move through the app list.

- Windows 10 layout (Classic Taskbar): its own Start menu (left rail with user, files, settings and power; alphabetical app list with a search field; flat tiles on the right, slide-up); Action Center quick tiles, sliders and notification panel in flat Windows 10 blue; Action Center bubble in the tray with the waiting count; the same state-aware tray, SIM signal, hidden-icons flyout, toast banners, drag-reorder, hover highlights, Windows shortcuts and MackDex M Start button as Windows 11. Opening quick settings, notifications or Start now closes the others in the Windows layouts.

- Windows 11: a small accent dot beside the clock while notifications are waiting; airplane mode now hides the SIM signal in the taskbar tray; pinned taskbar apps can be dragged to reorder (the scrolling bar no longer steals the touch).

- Windows 11: arrow keys and Enter move through the Start menu's apps (highlighted with an accent outline); the taskbar app right-click menu uses the Windows dark panel.

- Windows 11: the Start button is now the MackDex M instead of the four-pane logo; the tray has a hidden-icons chevron that opens a flyout of the eight system switches (tap to flip, lit when on).

- Windows layouts: Windows keyboard shortcuts (Win+D desktop, Win+E files, Win+L lock, Win+Tab Task View, Win+S search, Win+I settings, Win+A quick settings, Win+N notifications, Win+arrows snap/minimise, Alt+F4 close); the Mac shortcuts now apply only to the macOS layout. Notification banners now appear in every layout (bottom-right toast above the taskbar outside macOS). Taskbar apps can be dragged to reorder in every layout and bounce on launch. Windows desktop menu wording (Personalise, Display settings). Wider title-bar buttons with a red close on hover.

- Windows 11 taskbar tray now follows the system like the macOS bar: Do Not Disturb, Night Light, Dark Style, Battery Saver, Rotation Lock and airplane icons appear only while on, plus the SIM signal with its 5G/4G label. Taskbar buttons get a hover and press highlight, and the maximise button opens the snap layouts menu on long press or hover. Start-menu search results no longer show a letter heading.

- Windows 11 layout (Centred Taskbar): a real Start menu (search, Pinned grid, All apps with letter headings, Recommended recent apps, user and power along the bottom, slide-up animation); quick settings with three-per-row tiles that light up in the accent colour; notification panel in one dark rounded panel; no notification counter in the tray. Opening one flyout closes the Start menu.

- Menu-bar tray follows the system (macOS layout): Bluetooth, Wi-Fi, Do Not Disturb, Night Light, Dark Style, Battery Saver and Rotation Lock icons appear only while on; the sound icon appears only on vibrate or silent; airplane mode replaces Wi-Fi, SIM signal and speed with an aeroplane. Updates within a second of a change from the control panel, the system shade or Settings.
- Control panel: Battery Saver and Rotation Lock cards, an auto-brightness button beside the brightness slider, and Sound / Vibrate / Silent buttons under the volume slider.

- Top bar: the round notification counter is gone; a small red dot beside the clock shows when notifications are waiting.
- Touch: a slow tap on a Launchpad icon (held under about a second without moving) now opens the app instead of being ignored; Launchpad is rebuilt whenever the layout or screen size changed since it was last opened, which fixes pages drawn on top of each other. The desktop right-click menu no longer stays on screen after an app opens.

- Signal indicator follows the SIM: 5G (including 5G on a 4G tower), 4G or LTE (your choice under Appearance), 3G, 2G, live signal bars, and a dimmed crossed icon with no label when there is no SIM or no service. With Wi-Fi calling it shows the cellular radio, not IWLAN.
- MackDex's own screens follow the active desktop layout: macOS (grouped rounded cards, coloured icon tiles, blue), Windows 11 (bordered cards, cyan glyphs), Windows 10 (flat rows, blue glyphs), ChromeOS (large rounded cards, tonal chips). They switch at once when the layout changes, are dark only, and sit in a centred column on wide screens.

- Settings list restyled like System Settings: grouped rounded rows with coloured icon tiles.
- Desktop right-click menu renamed in macOS wording and gained "MackDex Settings…".

- Notification banners: a card slides in at the top right when a notification arrives, and goes after five seconds; tap it to open the notification (switch under Appearance > Notifications). On HyperOS, allow Autostart for MackDex or the system will not start the notification listener after an update.
- Hold the green button (or the maximise button) for a menu: tile the window to the left or right, fill the screen, or enter/leave full screen. A full-screen app is made a floating window first.

- Keyboard: Cmd (Windows key) + H or M minimises, Q or W closes, comma opens settings, Shift+3/4 takes a screenshot, Ctrl+Cmd+Left/Right tiles the window, Ctrl+Cmd+Up or F maximises. F3, Ctrl+Up and "Show All Windows" open HyperOS's overview (Mission Control). Cmd+Tab and Alt+Tab are HyperOS's own switcher.
- Launchpad: holding an icon at the screen edge turns the page; the page strip always settles on a whole page; holding an icon now lifts it for dragging, and a longer hold opens its menu.

- Launchpad: drag an icon beside another to reorder, or onto the middle of another to make a folder. Tap a folder to open it, rename it in the box at the top, and drag an app out of it to take it back. The arrangement is saved.
- The Quick Settings tile "MackDex desktop" now uses the M logo.

- Launchpad: hold an app and drag it onto the dock to pin it. A "Keep in Dock" label shows over the drop zone.

- Dock: drag a pinned app up and off the dock to unpin it. A "Remove" label shows once it is far enough, and the icon fades away with a poof on release.

- Dock: magnification now eases in and out, and pinned apps can be dragged sideways to reorder them. The order is saved.

- Dock: icons swell under a mouse pointer (switch under Appearance > Dock), and an app that is not running bounces three times as it opens.

- Menu bar shows live download/upload speed and, with a SIM, mobile signal bars and network type (5G/4G). The bar is opaque again so the system status bar no longer shows through it.

- Logo menu follows macOS order: About, System Settings, App Store, Force Quit, Sleep, Restart, Shut Down, Lock Screen. Force Quit stops the front app (needs Shizuku).

- Spotlight now searches contacts and files, and lists recent apps when the field is empty. Each is a switch under Appearance > Spotlight; turning one on grants its permission through Shizuku.
- Meta+Space and Ctrl+Space now fire when Space goes down, so they work with any keyboard.

- Spotlight: the search icon in the menu bar (or Ctrl+Space / Meta+Space) opens a centred search for apps, System Settings, quick sums (12*(3+4)) and the web. Arrow keys move, Return opens, Esc closes.
- Launchpad: apps now sit on swipeable pages with page dots, and Esc closes it.
- On-window buttons: back and forward at the left, minimise, maximise and close at the right.

- New setting, Appearance > Buttons for floating windows: keep them in the top bar (no lag, the default) or put them on each window. On-window buttons hide while the window is moved and fade back once it lands. The wrapper's lights now follow the Windows order too.

- Bar + Dock: the window buttons are macOS traffic lights (close, minimise, zoom, with symbols on hover) at the right of the menu bar, before the search icon, with back and forward beside the menus. Other layouts keep the Windows-style buttons.
- Dock: clicking the icon of the app in front minimises it, and the next click brings it back, so the icon works like the minus button.

- Floating windows no longer get a bar wrapped around them: back, forward, minimise, maximise and close now sit in the top bar, as they do for full-screen apps (the wrapper always trailed the window a little).

- Floating windows: the title bar and frame now wrap the app's real on-screen window (Xiaomi draws it about 11% smaller than its task), and dragging moves the app live with the bar instead of on release.

### Added

- **Dock strip:** in desktop mode the dock sits in the strip Android keeps free for navigation buttons, so apps end above it instead of running underneath. Can be turned off in Dock settings.
- **Recent apps** button in the top bar.
- **Global menus:** the top bar starts with the MackDex logo, then the name of the app in front and File, Edit, View, Go, Window and Help menus with the actions that work for any app.
- **Finder:** the file manager appears as Finder, keeps the first place in the dock, and is followed by a Launchpad button and a divider.
- **macOS-style menus:** fixed-width menus with separators, section headers and shortcut hints; the logo opens a system menu with settings, layout, tablet mode, screenshot, shut down and lock.
- **Control Centre after macOS:** toggle tiles whose round icon turns blue when on, Display and Sound tiles with thick pill sliders, and a row of quick actions.
- **Traffic lights:** in Bar + Dock a floating window's title bar carries the red, yellow and green buttons at the left with the title centred, as on macOS; the back and forward buttons stay at the right. Can be turned off in Appearance.
- **Launchpad:** the app drawer in Bar + Dock fills the screen above the dock, with a centred search field and folders in a seven-column grid.
- **Spotlight and Control Centre icons** in the menu bar: the first opens Launchpad's search, the second the Control Centre.
- **Title bar follows the window:** the bar and its frame appear about 130 ms after a window changes size, instead of lagging behind it, and fade in.
- **Narrow screens:** menus that do not fit beside the clock drop out from the right, Help first.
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
- Window buttons were missing for apps whose window the accessibility service cannot read yet (Chrome, WhatsApp, Camera and others); the system's task list now fills in.
- Split-screen halves and two-pane apps such as Settings count as docked, not floating.
- Apps from third-party launchers (the old Smart Dock, for example) are treated as apps, not as the desktop.
- Permission prompts no longer take the app's place as the front app.
- MackDex's own settings window gets its title bar when it floats.
- MackDex's own settings screen now has window buttons, and Home returns from it to the desktop.
- The dock strip no longer shows on the lock screen.
- Other home screen apps no longer appear in the dock as running apps.

## 0.1.0

First MackDex release. It is inspired by Smart Dock 1.15.0 and keeps its windowing, dock and settings.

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
