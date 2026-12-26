# Frequently asked questions

Short answers. Longer ones: [install guide](INSTALL.md), [terminal guide](TERMINAL.md), [zsh notes](ZSH.md),
[release history](RELEASES.md).

## The basics

**What is MackDex?**
An open-source desktop shell for Android. It gives a phone or tablet a macOS, Windows 11, Windows 10 or ChromeOS desktop:
a top bar or taskbar, a dock, a Start menu or launcher, floating windows, widgets, shortcuts and a terminal. Your Android
apps run in the windows.

**Can it run Windows or Mac programs?**
No. It runs the Android apps you already have. It is a desktop for Android, not an emulator.

**Is it free?**
Yes. It is free and open source (GNU GPL v3). There are no ads and nothing leaves your device. If you want to help, see
[Support](#support-and-community).

**Which Android versions and devices work?**
Android 11 or newer. It was built and tested on a Redmi Pad Pro 5G (Android 16, HyperOS 3) and checked on a Samsung Galaxy
S24 (phone, Android 17). Other brands are meant to work through the standard-Android path, but have not all been tried;
tell us how it goes.

**Do I need root, a computer or Shizuku?**
No. MackDex pairs with your phone's own Wireless debugging once (a six-digit code) and runs its own small helper. A computer
is only an optional alternative for that one step.

**Does it work on a phone?**
Yes. MackDex sizes itself to the screen, and desktop mode holds the screen in landscape. A phone plus a TV or monitor, a
keyboard and a mouse makes a small computer.

## Installing

**Chrome says "File might be harmful".**
That appears for every APK that does not come from the Play Store. Tap **Download anyway**.

**"App blocked to protect your device" or "App not installed".**
Google Play Protect blocks some apps that ask for accessibility access (seen in India). Switch **Scan apps with Play
Protect** off in the Play Store settings, install MackDex, then switch it on again. The install guide has the steps.

**The accessibility and notification switches are greyed out.**
Open MackDex's App info and switch on **Allow restricted settings** (on stock Android it is in the three-dot menu; on
Xiaomi it is under Advanced settings). Then try again.

**The stock launcher comes back after a restart.**
Open MackDex once. On Xiaomi, check that **Pause app activity if unused** is off and Autostart is allowed for MackDex.

**How do I update?**
Download the new APK from the Releases page and install it over the old one. Your settings, widgets and profile stay.
Updates are signed with the same key, so Android treats them as an update.

**How do I remove it?**
Switch the MackDex desktop tile off (your normal launcher returns), then uninstall the app like any other. The helper's
files in `/data/local/tmp` are removed too.

## Using the desktop

**How do I switch between macOS, Windows and ChromeOS looks?**
Settings, Appearance, Layout, or the layout list in the MackDex menu. Open windows stay open.

**Windows key shortcuts open my phone maker's own panels.**
On Xiaomi HyperOS the system reads the Windows/Cmd key first. Use **Ctrl+Alt plus the same letter**. Settings, Keyboard lets
you change every shortcut or add your own.

**How do I add or remove widgets?**
Long-press or right-click the desktop, **Add widget**. Press and hold a widget to move it; right-click or long-press it for
**Remove widget**. **Remove all widgets** is in the desktop menu. MackDex's own widgets: clocks, calendar, up next,
weather, battery, storage and memory, notes, reminders, now playing, focus timer, clipboard, calculator and the round
**network gauge** (live speed, connection type, SIM). Widgets from your apps work too.

**How do I open the desktop menu with a mouse?**
Right-click the empty desktop (or press and hold with the left button, or press the Menu key). It offers wallpaper, display
settings, Add widget, Remove all widgets, Terminal and MackDex Settings.

**The picture on my TV has black bars at the sides.**
Screen mirroring (Miracast) copies the tablet's 16:10 picture into the TV's 16:9 frame, so the TV draws bars; that is done by
Android's cast system, not by MackDex. To fill more of the TV, use a cable or a display that Android treats as a second
screen, or lower the tablet's own resolution to 16:9 in its display settings. To make the bar, dock, widgets and text larger
or smaller on any screen, use **Settings, Appearance, Interface size** (Automatic, six presets, or Custom with a slider from
50% to 200%).

**Can I join video meetings with MackDex?**
Yes, in the browser. Right-click the desktop, choose **Meetings**, paste the link, and tick Desktop site in the browser menu.
The meeting sees your real browser and device. See [WORK.md](WORK.md).

**What are the dot and the bar under dock icons?**
A small dot means the app is open in the background. A short bar means it is the app in front. Terminal windows count under
the Terminal icon.

**Where is the Support (heart) button?**
The red heart in the dock opens **Support MackDex**: star the project on GitHub, join the Discord, tell a friend, send
feedback, and follow the developer. A donate button will appear there when a donation link exists.

**Can I use it on a TV or monitor?**
Yes: cast or cable the screen out, and pair a Bluetooth keyboard and mouse. A cast screen just repeats the tablet's picture,
which is how Miracast works, so MackDex does not put apps on it separately.

## The terminal

**What does the terminal give me?**
zsh with history, completion and colours, plus `jq` and `less`. `sudo` / `mdx` run one command at shell level (the level of
`adb shell`) behind a password you choose. `tx` runs commands in Termux. Details: [TERMINAL.md](TERMINAL.md).

**Do I need to download anything for the terminal?**
Nothing for the basics: zsh, `jq` and `less` are inside the app. **Optional**: Oh My Zsh (Terminal menu, Oh My Zsh,
Download and install; one download from github.com) and **Termux** (F-Droid or its GitHub releases, not the Play
Store) if you want `tx` and a package manager (`pkg install python git openssh ...`).

**It asks for a password.**
That is the MackDex shell password you create the first time you use `sudo` or `mdx`. It is separate from your screen lock,
kept only as a salted hash, and typed in the terminal with one `*` per key. `mdx passwd` changes it.

**What is the Termux bridge?**
An optional switch (`tx --bridge on`) that lets scripts in Termux ask MackDex to run a command at shell level. Every
command is shown in a MackDex terminal and needs your password there, like `sudo`. It is off until you switch it on, and
`tx --bridge off` removes it. See [TERMINAL.md](TERMINAL.md).

**Termux says "permission denied" or does not answer.**
Open `tx --setup`, tap **Set up**. If your Termux is a build MackDex cannot edit, the page shows one line to paste into
Termux once.

**Does the terminal work on 32-bit or x86 phones?**
It starts with Android's own `sh`. zsh, `jq` and `less` are also built for 32-bit ARM and x86_64 and tried once per
version; if they do not start, MackDex keeps using `sh`.

## Privacy and safety

**What does MackDex collect?**
Nothing. There is no account, no analytics and no server of ours. Your name, photo and handles on the Account page stay on
the device. Weather is off until you turn it on (it then asks Open-Meteo for the forecast).

**Why does it need accessibility and notification access?**
Accessibility lets it see which windows are open and draw the bar and dock; notification access feeds the notification
centre. Both stay on the device.

**What about the open debug port?**
To keep window control working when Wi-Fi drops, MackDex puts the debug daemon in TCP mode (port 5555). A computer that is
not already trusted still has to be allowed on the device. You can turn it off in Settings, Advanced. Read
[the security note](../README.md#what-the-debug-link-means-for-security).

## Support and community

**How can I help?**
Star the repository, tell a friend, report bugs, test on a device we have not tried, or join the Discord. A donation link
is planned and will be shown in the Support page and in the README when it exists.

**Where do I ask questions?**
The **Dynamic Mack Discord**: <https://discord.gg/8YBNjNqHh2>. Bugs and ideas can also go to the
[issue tracker](https://github.com/mayank-sarathe/MackDex/issues/new/choose), or use **Contact** inside MackDex.

**Is MackDex affiliated with Apple, Microsoft or Google?**
No. It only borrows layouts people already know. All trademarks belong to their owners.
