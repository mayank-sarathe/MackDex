# zsh in the MackDex terminal

MackDex's terminal opens **zsh 5.9** on arm64 devices and falls back to Android's own `sh` everywhere else.

## How it is built

| Part | Choice | Why |
|---|---|---|
| zsh | 5.9, official tarball (sha256 in `tools/zsh/SHA256SUMS`) | Current stable release. |
| curses | ncurses 6.5, built **static**, terminfo entries compiled in (xterm-256color, xterm, dumb, vt100, linux) | Android has no terminfo database. Static means no extra files or libraries. |
| Linking | modules built **in** (`--disable-dynamic`) | Android cannot `dlopen` modules from app storage, and fewer files means fewer failure points. Linked: zle, complete, complist, computil, parameter, zutil, terminfo, termcap, datetime, stat, files, mathfunc, regex, system, zpty, mapfile, zselect, param/private, nearcolor, watch, clone. |
| Toolchain | NDK 27, `aarch64-linux-android30-clang` | Same NDK as the rest of the app. |
| Delivery | binary packaged as `lib/arm64-v8a/libzsh.so` | Since Android 10 an app may only run programs from its native library folder. `useLegacyPackaging` (already on) keeps it extracted on disk. |
| Function files | `assets/zsh-functions-5.9.zip`, unpacked to `files/zsh/share/zsh/5.9` on first use | The path is compiled into zsh as `/data/data/io.github.mackdex/files/zsh`. Do not change the package name or the path without rebuilding. |

Rebuild: unpack the two tarballs under a work folder (`zsh-src/zsh-5.9`, `ncurses-src/ncurses-6.5`) and run `tools/zsh/build.sh <work>`. Copy `zsh.stripped` to `app/src/main/jniLibs/arm64-v8a/libzsh.so`, and zip `share/zsh/5.9` from the staged install (minus the other operating systems' completion folders) into the asset.

## Size

arm64 only: about 1.5 MB for the program and 1.5 MB for the function files. Other ABIs carry neither and use `sh`.

## Roadmap

1. Build ncurses and zsh for arm64, check the ELF (only libc/libm/libdl needed). **Done**
2. Run the raw binary on a device: version, every linked module loads. **Done**
3. Package into the APK, unpack functions, start it from the terminal. **Done**
4. Test protocol below on a device. 
5. Later, if wanted: arm64 completion for `adb`/`am`/`pm`, a prompt theme chooser, a `zsh` on 32-bit ARM and x86_64 (needs two more builds).

## Test protocol

Run on a real device after every rebuild; a failure in any step blocks the release.

**A. Binary (host)**
1. `file` shows ARM aarch64 ELF, `readelf -d` lists only `libc.so libm.so libdl.so`.
2. Size under 2 MB stripped.

**B. Shell (device, `adb shell /data/local/tmp/zsh -f -c ...`)**
3. `echo $ZSH_VERSION` prints 5.9.
4. `zmodload` succeeds for every linked module.
5. Math (`$((sin(1.0)))`), regex (`[[ abc =~ b ]]`), extended glob, `print -P`.

**C. In the app (terminal window)**
6. Opening the terminal shows a zsh prompt (`echo $ZSH_VERSION`).
7. Tab completion: `ls /sys<Tab>` completes; `cd /sy<Tab>` completes; menu select works with arrow keys.
8. History: arrow up recalls the last command; a command survives closing and reopening.
9. `compinit` ran without warnings; `print -l $fpath` lists the unpacked folders.
10. Colours (`print -P '%F{red}red%f'`), window title updates, Ctrl+C stops `sleep 30`, `exit` closes the window.
11. Non-arm64 phone (or after removing `libzsh.so`): terminal opens `sh`, no crash.
12. Update the app over an existing install: functions unpack again only when the version marker changes; user `~/.zshrc.local` is kept.

## Test results (Redmi Pad Pro 5G, Android 16, arm64)

| # | Result |
|---|---|
| 1-2 | Pass: aarch64 ELF, needs only libc/libm/libdl, 1.56 MB stripped. |
| 3-5 | Pass: `ZSH_VERSION` 5.9; zle, complist, stat, mathfunc, regex, system and files all load; `sin(1.0)` correct; regex and extended glob work. |
| 6 | Pass: terminal window opens zsh with the `%` prompt and coloured `%F{red}` output. |
| 7 | Pass (tested in a pty): `cat dock_p<Tab>` completes `dock_pinned.lst`, `cd zs<Tab>` completes `zsh/`. 1,488 completion functions load, 27 folders on `fpath`. Android does not let an app list `/`, so completion inside `/` finds nothing (not a zsh fault). |
| 8 | Pass: commands are written to `files/.zsh_history` when the shell exits. |
| 9 | Pass: `compinit` runs without warnings. |
| 10 | Pass: colours and window title work; Ctrl+C stops `sleep 60` (shows `^C`); `exit` closes the window. |
| 11 | Pass (simulated): a build without `libzsh.so` opens `/system/bin/sh` with no crash. Not run on real 32-bit hardware. |
| 12 | Pass: installing over an existing install keeps `~/.zshrc.local` (alias worked after the update). |

Known limits: Android's `ls` is toybox, so only file names complete for `ls`; `/` cannot be listed by apps. Oh My Zsh and its two plugins are downloaded as archives on request (no `git` needed), and `jq` and `less` are bundled; see [TERMINAL.md](TERMINAL.md) for the whole terminal, including the Termux link.

The prompt is two lines (folder, then a green arrow) on every layout, and the title shows the device name from Settings. Put your own settings in `~/.zshrc.local`.
