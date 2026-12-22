# The MackDex terminal

MackDex has its own terminal. It opens **zsh** (on arm64 phones; Android's `sh` elsewhere), runs commands at **shell level** on request, and can run commands in, or open a full session of, **Termux**. This page explains what each part does, how to set it up, and how it compares with the usual "Termux + Shizuku + rish" arrangement.

<p align="center">
  <img src="screenshots/terminal-tx.jpg" alt="MackDex terminal: zsh, jq, and a command run in Termux with live output" width="100%">
</p>

## What is in the box

| Part | What it is | Needs |
|---|---|---|
| **Terminal** | zsh 5.9 with history, completion, colours, `jq` and `less` (arm64). | Nothing. Opens from the dock, Start menu, launcher or Spotlight. |
| **`sudo` / `mdx`** | Run one command as the Android **shell** user (the same level as `adb shell`), through MackDex's own helper. | The helper connected (Wireless debugging, set up once) and a MackDex password. |
| **`tx`** | Run a command **in Termux** from the MackDex terminal and watch the output live. | Termux installed and set up (below). |
| **Termux window** | A full Termux session in a MackDex tab (`tx -i`). | Same as `tx`. |
| **Exchange folder** | `tx --put/--get/--ls` move files between MackDex and Termux. | Same as `tx`. |
| **Oh My Zsh + plugins** | Optional themes, plugins, autosuggestions and syntax colouring. | Internet, once. |

## Shell level: `sudo` and `mdx`

```
sudo pm list packages | head      # one command as the shell user
mdx id -u                          # prints 2000
mdx log                            # the audit log
mdx passwd                         # change the MackDex password
```

- The first time you run one, MackDex asks you to **create a password**. It is typed in the terminal itself, one `*` per key (so you can see it is being taken), like the Linux terminals that do the same (`[sudo] password for shell:`). Only a salted hash is stored (PBKDF2) and repeated wrong tries lock it for a while.
- Harmless commands run straight away. Risky ones (`reboot`, `pm`, `cmd`, `settings`, `svc`, `rm -r`, and similar) ask for the password; after you enter it you have a five-minute window.
- Every use is written to a local log you can read with `mdx log`.
- It runs through MackDex's built-in debug link. There is no Shizuku and no `rish` to install.

## Termux: `tx`

MackDex does **not** bundle Termux. It talks to the real one, so you get Termux's whole package world (`pkg install python git openssh ...`) without MackDex growing.

### One-time setup

1. Install Termux from **F-Droid** or its **GitHub releases** (the Play Store build is old and unsupported).
2. In MackDex's terminal type `tx --setup` (or open **Terminal menu, Termux**).
3. Tap **Set up**. MackDex allows itself to run commands in Termux, switches on Termux's `allow-external-apps` setting where it is able to, and tests the connection.
4. On Termux builds MackDex cannot edit, the page shows one line to paste into Termux once: `mkdir -p ~/.termux && echo "allow-external-apps = true" >> ~/.termux/termux.properties`.

**Remove access** on the same page turns all of it off again.

<p align="center">
  <img src="screenshots/termux-setup.jpg" alt="The Termux setup page with every step ticked" width="80%">
</p>

### Using it

```
tx pkg update                 # runs in Termux, output appears live
tx python script.py           # exit codes are kept (echo $?)
tx sh -c 'echo $PREFIX'       # quote what Termux should expand, not zsh
tx -i                         # a full Termux session in a new MackDex window
tx --put report.txt           # send a file to ~/mackdex-exchange in Termux
tx --get result.csv out.csv   # bring a file back into MackDex
tx --ls                       # what is in the exchange folder
```

Ctrl+C stops the command inside Termux too.

**Typing reaches the command.** What you type (or pipe in) goes to the command's standard input, line by line, like `ssh` without `-t`: `echo data | tx cat`, or `tx sh -c 'read name; echo hi $name'` and then type the name. Add `-n` (`tx -n cmd`) to send nothing, for example inside a `while read` loop. Programs that need a real terminal (full-screen editors, `python` with no script) still need `tx -i`.

**Tab completion.** `tx` completes its options, Termux's programs, and file names inside Termux (a quick listing is fetched through Termux, so the first Tab can take a moment).

### Safety rules

- Plain commands run without a prompt. **Sensitive** ones (installing packages, `curl | sh`, `ssh`, editing shell start-up files, `am`/`pm`/`su`) ask for the MackDex password once, then stay open for five minutes. **Dangerous** ones (`rm -r`, `dd`, `mkfs`, removing packages, `git reset --hard`, ...) ask **every time**.
- The Termux session window asks for the password every time it opens.
- The exchange folder is the only file path between the two apps. MackDex only sends or receives files inside its own folders, never its secrets (debug key, audit log, shell history), never overwrites an existing file or a shell start-up file, and limits names and size (64 MB).
- The way back from Termux into MackDex's shell level is **off** until you switch it on (next section).
- All of it is in `mdx log tx`.

## Termux to MackDex: the optional bridge

Off by default. `tx --bridge on` (asks your password every time) puts a small `mdx` program into Termux. Typing `mdx pm list packages` in Termux then makes MackDex open a **MackDex terminal window** that shows the exact command and asks for the MackDex password **inside the terminal, like `sudo`** (one `*` per key), not in a pop-up. You can also type `mdx approve` in any MackDex terminal you already have open (`mdx deny` says no). Only after the right password does the command run at shell level, and its output and exit code come back to Termux.

<p align="center">
  <img src="screenshots/terminal-bridge.jpg" alt="mdx approve: the command Termux asked for and the password prompt" width="90%">
</p>

- **Every** command is approved on its own, with the password; nothing rides on an earlier yes. Commands over 600 characters are refused, so nothing can hide past the end of what the window shows. Dangerous ones (`rm -r`, `pm uninstall`, `reboot`, ...) get a red warning.
- Ctrl+C at the password prompt, three wrong passwords, or two minutes of silence is a "no".
- A random secret, stored only in Termux's `~/.mackdex/bridge` (mode 600) and in MackDex, is needed to even be answered; the port listens on the device's loopback only.
- Any program running in Termux can ask, because they all share Termux's files, but none can get an answer without you typing the password in MackDex.
- `tx --bridge status` shows the state, `tx --bridge off` (or **Remove access** on the Termux page) removes the program and the secret. Everything is in `mdx log bridge`.

## Oh My Zsh and plugins

Nothing extra is installed until you ask. In the terminal: **menu (three lines), Oh My Zsh**:

1. **Download and install** fetches the project's archive from `github.com/ohmyzsh/ohmyzsh` (a few MB, HTTPS) and unpacks it inside MackDex. No `git` needed.
2. **Add plugins** fetches `zsh-autosuggestions` (grey suggestions from your history, accept with the right arrow) and `zsh-syntax-highlighting` (commands go green or red as you type) from `github.com/zsh-users`.
3. Open a **new** terminal window. The plugins switch on by themselves; choose a theme or other plugins in `~/.zshrc.local` (`ZSH_THEME=...`, `plugins=(...)`).

**Remove** in the same menu deletes it all. Your own settings live in `~/.zshrc.local` and are never overwritten.

## Termux + Shizuku + rish versus the MackDex terminal

| | Termux + Shizuku + `rish` | MackDex terminal (built-in helper + `tx`) |
|---|---|---|
| Linux packages (`python`, `git`, `ffmpeg`, `ssh`, ...) | Yes, all of Termux | Yes, through Termux (`tx`, `tx -i`). The MackDex side itself only has Android's tools plus zsh, `jq`, `less` |
| Shell-level commands | `rish` inside Termux, after Shizuku is running | `sudo` / `mdx` in the MackDex terminal, no Shizuku |
| Second app for shell level | Shizuku (install, start it with Wireless debugging or adb after every reboot, copy `rish` files, set `RISH_APPLICATION_ID`) | None. MackDex starts and heals its own helper |
| Termux scripts can use shell level | **Yes**: `rish` works inside any Termux script, silently | Only if you switch on the bridge, and then every command is approved in a MackDex window with the password |
| Password and audit for shell level | None: any program in Termux can call `rish` once allowed | Password, risk gate and audit log |
| Setup | About ten manual steps | Install Termux, tap **Set up** once |
| Live output, Ctrl+C, exit codes between the two | n/a (one app) | Yes (`tx`) |
| Full interactive Termux inside the desktop | Termux's own window | A MackDex tab (`tx -i`) |

So: **for a heavy Linux workflow nothing replaces Termux itself, and MackDex does not try to.** What MackDex adds is the desktop around it, shell level without a second app, and a protected link between the two. If you want Termux scripts to run shell-level commands themselves, Shizuku with `rish` still does that, and MackDex does not stop you from using it.

## Known limits

- `zsh`, `jq` and `less` are built for arm64 (tested on real phones), 32-bit ARM and x86_64 (compiled and checked to load, not yet run on real hardware). On a 32-bit or x86_64 device MackDex tries zsh once per version and keeps using Android's `sh` if it does not start.
- Shell level needs the helper connected: Wi-Fi on and Wireless debugging paired once. Without Wi-Fi after a restart there is nothing to reconnect to, and the terminal says so.
- `tx` needs Termux installed and set up. Without it `tx` explains what to do.
- On Xiaomi (HyperOS/MIUI), Termux must be allowed to run in the background, or the first `tx` after a long idle can take a few seconds while Termux starts.
- Full-screen programs (editors, REPLs) need `tx -i`: `tx` gives the command a pipe, not a terminal.
- The password is typed in the terminal with one `*` per key and a working Backspace.
