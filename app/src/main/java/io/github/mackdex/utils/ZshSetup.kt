package io.github.mackdex.utils

import android.content.Context
import android.os.Build
import java.io.File
import java.util.zip.ZipInputStream

/**
 * zsh 5.9, built for Android arm64 and shipped inside the app as libzsh.so (Android only lets an
 * app run programs that sit in its native library folder). Its function files (completion and
 * helpers) are unpacked from the assets on first use. Phones that are not arm64 do not have it,
 * and the terminal uses Android's sh there. See docs/ZSH.md.
 */
object ZshSetup {
    private const val VERSION = "5.9"
    private const val MARKER = ".unpacked-$VERSION-1"

    /** The zsh program, or null when this device does not have one. */
    fun binary(context: Context): File? {
        val f = File(context.applicationInfo.nativeLibraryDir, "libzsh.so").takeIf { it.canExecute() } ?: return null
        // The arm64 program is proven on real phones. The 32-bit ARM and x86_64 ones are tried once per app version
        // (a one-line command): if it does not run on this device the terminal keeps using Android's own sh.
        if (android.os.Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a") return f
        val prefs = context.getSharedPreferences("zsh_check", Context.MODE_PRIVATE)
        val key = "ok_" + try { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode } catch (_: Exception) { 0L }
        if (prefs.contains(key)) return if (prefs.getBoolean(key, false)) f else null
        val ok = try {
            val p = ProcessBuilder(f.path, "-f", "-c", "print -r -- mdx-ok").redirectErrorStream(true).start()
            if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); false }
            else p.inputStream.bufferedReader().readText().trim() == "mdx-ok"
        } catch (_: Exception) { false }
        prefs.edit().putBoolean(key, ok).apply()
        return if (ok) f else null
    }

    /**
     * `less` and `jq`, small programs built from source for arm64 and carried in the app. Android only runs programs from
     * the app's native library folder, where they have lib...so names, so a folder of links gives them their real names.
     * Returns that folder, or null where the device has none of them (other processors).
     */
    fun toolsDir(context: Context): File? {
        val dir = File(context.filesDir, "bin")
        var any = false
        for (name in listOf("jq", "less")) {
            val lib = File(context.applicationInfo.nativeLibraryDir, "lib$name.so")
            if (!lib.canExecute()) continue
            any = true
            val link = File(dir, name)
            try {
                dir.mkdirs()
                if (!link.exists() || android.system.Os.readlink(link.path) != lib.path) { link.delete(); android.system.Os.symlink(lib.path, link.path) }
            } catch (_: Exception) { any = any && link.exists() }
        }
        return if (any) dir else null
    }

    /** What to add after the system folders in PATH ("" when there are no extra tools). */
    fun toolsPath(context: Context): String = toolsDir(context)?.let { ":${it.absolutePath}" } ?: ""

    /** Where zsh finds its files: the path is compiled into the binary, so it must not change. */
    private fun share(context: Context) = File(context.filesDir, "zsh/share/zsh/$VERSION")

    /** Unpacks the function files once per version. Returns false if that failed. */
    fun prepare(context: Context): Boolean = try {
        val dir = share(context)
        if (!File(dir, MARKER).exists()) {
            dir.deleteRecursively()
            dir.mkdirs()
            ZipInputStream(context.assets.open("zsh-functions-$VERSION.zip")).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    val out = File(dir, entry.name)
                    if (!out.canonicalPath.startsWith(dir.canonicalPath)) return@forEach
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            File(dir, MARKER).writeText("ok")
        }
        true
    } catch (e: Exception) {
        false
    }

    /** The user's startup file: prompt, completion, history and a few aliases. */
    fun writeConfig(context: Context, user: String, host: String): File {
        val home = File(context.filesDir, "zsh/home").apply { mkdirs() }
        // Two lines, like a modern shell prompt: the folder in teal, then a green arrow to type after.
        val prompt = "%F{#4fc1b9}%~%f"
        val arrow = "%F{green}❯%f "
        File(home, ".zshrc").writeText(
            """
            # Written by MackDex each time the terminal opens; put your own settings in ~/.zshrc.local
            HISTFILE=${context.filesDir.absolutePath}/.zsh_history
            HISTSIZE=5000
            SAVEHIST=5000
            setopt autocd extendedglob interactivecomments sharehistory histignoredups promptsubst
            bindkey -e
            autoload -Uz compinit && compinit -u -d ${context.cacheDir.absolutePath}/.zcompdump
            # Android's ls (toybox) confuses zsh's option completion for ls, so complete only file names.
            compdef _files ls
            zstyle ':completion:*' menu select
            zstyle ':completion:*' matcher-list 'm:{a-z}={A-Z}'
            PROMPT="$prompt"$'\n'"$arrow"
            precmd() {
              print -Pn "\e]0;$user@$host:%~\a"
              [[ -n ${'$'}_mdx_first ]] && print
              _mdx_first=1
            }
            # Long output scrolls instead of flying past (less is carried in the app on arm64).
            (( ${'$'}+commands[less] )) && { export PAGER=less; export LESS=-FRX; }
            alias ll='ls -la'
            alias la='ls -A'
            alias ..='cd ..'
            alias ...='cd ../..'
            # sudo / mdx: run a command at shell level, after MackDex asks you (see docs). Without them, this
            # terminal has only MackDex's own permissions.
            ${io.github.mackdex.privileged.MdxClient.ZSH_AUTH}
            _mdx_call() {
              [[ -n ${'$'}MDX_PORT ]] || { print -u2 "mdx: not available in this window"; return 127 }
              local verb=${'$'}1; shift
              local cmd="${'$'}{(j: :)${'$'}{(@q)@}}"
              # RANDOM and $$ repeat in the subshells of a pipeline or $(...), so add the pid of a fresh process: two quick calls must never share a file.
              local ef=${'$'}{TMPDIR:-/data/local/tmp}/.mdx-exit.${'$'}${'$'}.${'$'}RANDOM.${'$'}(cut -d' ' -f1 /proc/self/stat)
              : > ${'$'}ef
              local len=${'$'}(printf %s "${'$'}cmd" | LC_ALL=C wc -c); len=${'$'}{len//[^0-9]/}
              [[ ${'$'}verb == run ]] && { _mdx_auth "${'$'}cmd" || return 1 }
              [[ ${'$'}verb == tx || ${'$'}verb == txi ]] && { _mdx_auth "${'$'}cmd" tx || return 1 }
              # The feeder below runs detached from the terminal; give it its own copy of what was typed or piped in.
              local sfd=-1
              [[ ${'$'}verb == txi ]] && exec {sfd}<&0
              # The request goes out and the connection stays open until the command is done, so that Ctrl+C
              # (which ends nc) tells MackDex to stop the command. The feeder ends when the done marker appears.
              {
              nc 127.0.0.1 ${'$'}MDX_PORT < <(
                printf '%s %s %s %s\n' ${'$'}MDX_TOKEN ${'$'}verb ${'$'}ef ${'$'}len; printf %s "${'$'}cmd"
                if [[ ${'$'}verb == txi ]]; then
                  # What is typed (or piped in) goes to the command's input, line by line, until it ends.
                  zmodload zsh/zselect 2>/dev/null
                  local line eof=0
                  while [[ ! -e ${'$'}ef.done ]] && kill -0 ${'$'}${'$'} 2>/dev/null; do
                    if (( eof )); then sleep 0.2; continue; fi
                    zselect -t 10 -r ${'$'}sfd 2>/dev/null || continue
                    if IFS= read -r line <&${'$'}sfd; then printf 'i %s\n' "${'$'}(print -rn -- "${'$'}line"${'$'}'\n' | base64 -w0)"
                    else [[ -n ${'$'}line ]] && printf 'i %s\n' "${'$'}(print -rn -- "${'$'}line" | base64 -w0)"; printf 'e\n'; eof=1; fi
                  done
                else
                while [[ ! -e ${'$'}ef.done ]] && kill -0 ${'$'}${'$'} 2>/dev/null; do sleep 1; done
                fi
                rm -f ${'$'}ef.done
              )
              } always {
                : > ${'$'}ef.done
                (( TRY_BLOCK_INTERRUPT )) && rm -f ${'$'}ef
              }
              (( sfd >= 0 )) && exec {sfd}<&-
              local rc=${'$'}(<${'$'}ef 2>/dev/null); rm -f ${'$'}ef
              return ${'$'}{rc:-1}
            }
            _mdx_help() { print -u2 "usage: ${'$'}1 <command>   run at shell level (asks for your password)\n       ${'$'}1 -k          forget the password (ask again)\n       ${'$'}1 passwd      set or change the password\n       ${'$'}1 -i          open MackShell (interactive shell level)\n       ${'$'}1 log [-a] [-n N] [word]   show what ran at shell level"; }
            sudo() { case ${'$'}1 in -k) _mdx_call forget;; -i|-s) _mdx_call shell;; -h|--help|'') _mdx_help sudo; return 2;; --) shift; _mdx_call run "${'$'}@";; *) _mdx_call run "${'$'}@";; esac }
            mdx() { case ${'$'}1 in log) shift; _mdx_call log "${'$'}@";; -k|forget) _mdx_call forget;; -i|shell) _mdx_call shell;; passwd) _mdx_passwd;; approve) _mdx_approve;; deny) _mdx_raw bdeny "" >/dev/null;; -h|--help|help|'') _mdx_help mdx; return 2;; run) shift; _mdx_call run "${'$'}@";; *) _mdx_call run "${'$'}@";; esac }
            tx() { case ${'$'}1 in --put) shift; (( ${'$'}# )) || { print -u2 "usage: tx --put FILE [NAME]"; return 2 }; local f=${'$'}{1:A}; shift; _mdx_call tx --put "${'$'}f" "${'$'}@";; --get) shift; (( ${'$'}# )) || { print -u2 "usage: tx --get NAME [DEST]"; return 2 }; local n=${'$'}1 d=${'$'}{2:-${'$'}PWD/${'$'}1}; _mdx_call tx --get "${'$'}n" "${'$'}{d:A}";; --ls) _mdx_call tx --ls;; --setup|setup) _mdx_call txsetup;; -i|--shell|shell) _mdx_call txshell;; -h|--help|'') print -u2 "usage: tx <command>   run it in Termux, output live (Ctrl+C stops it)\n       tx -i          open a full Termux session in a new window\n       tx -n <command>   do not pass your typing to the command\n       tx --put FILE [NAME] / tx --get NAME [DEST] / tx --ls   exchange folder shared with Termux\n       tx --bridge on|off|status   let Termux's mdx command reach MackDex's shell level (asks your password)\n       tx --setup     check or finish the Termux setup"; return 2;; -n) shift; _mdx_call tx "${'$'}@";; --) shift; _mdx_call txi "${'$'}@";; *) _mdx_call txi "${'$'}@";; esac }
# Tab completion for tx: its options, Termux's programs, and file names inside Termux (a quick listing through tx -n).
            _tx_ls() { tx -n ls -1Ap -- "${'$'}1" 2>/dev/null }
            _tx() {
              local pre=${'$'}PREFIX dir base rd
              local -a entries dirs files
              if (( CURRENT == 2 )); then
                compadd -- --put --get --ls --setup -i -n
                if [[ ${'$'}PREFIX != -* ]]; then
                  (( ${'$'}{+_tx_bin} )) || typeset -ga _tx_bin; (( ${'$'}{#_tx_bin} )) || _tx_bin=("${'$'}{(@f)${'$'}(_tx_ls /data/data/com.termux/files/usr/bin)}")
                  compadd -- ${'$'}{_tx_bin:#}
                fi
                return
              fi
              if [[ ${'$'}{words[2]} == --put ]]; then _files; return; fi
              if [[ ${'$'}{words[2]} == --get && CURRENT -ge 4 ]]; then _files; return; fi
              if [[ ${'$'}{words[2]} == --get ]]; then rd=mackdex-exchange; dir=''; base=${'$'}pre
              else
                if [[ ${'$'}pre == */* ]]; then dir=${'$'}{pre%/*}/; base=${'$'}{pre##*/}; else dir=''; base=${'$'}pre; fi
                rd=${'$'}{dir:-./}
                [[ ${'$'}rd == '~/'* ]] && rd=./${'$'}{rd#'~/'}
                [[ ${'$'}rd == '~' || ${'$'}rd == '~/' ]] && rd=./
              fi
              entries=("${'$'}{(@f)${'$'}(_tx_ls "${'$'}rd")}")
              dirs=(${'$'}{(M)entries:#*/}); files=(${'$'}{entries:#*/})
              (( ${'$'}{#dirs} )) && compadd -S '' -P "${'$'}dir" -- ${'$'}dirs
              (( ${'$'}{#files} )) && compadd -P "${'$'}dir" -- ${'$'}files
            }
            compdef _tx tx
            [ -f ${'$'}HOME/.zshrc.local ] && . ${'$'}HOME/.zshrc.local
            # Oh My Zsh, once installed from the Terminal menu. Set ZSH_THEME or plugins=(...) in ~/.zshrc.local.
            if [[ -r ${'$'}HOME/.oh-my-zsh/oh-my-zsh.sh ]]; then
              export ZSH=${'$'}HOME/.oh-my-zsh
              export ZSH_CACHE_DIR=${context.cacheDir.absolutePath}/ohmyzsh
              ZSH_THEME=${'$'}{ZSH_THEME-robbyrussell}
              DISABLE_AUTO_UPDATE=true; DISABLE_UPDATE_PROMPT=true; ZSH_DISABLE_COMPFIX=true
              if (( ! ${'$'}{+plugins} )); then
                plugins=()
                [[ -r ${'$'}ZSH/custom/plugins/zsh-autosuggestions/zsh-autosuggestions.plugin.zsh ]] && plugins+=(zsh-autosuggestions)
                [[ -r ${'$'}ZSH/custom/plugins/zsh-syntax-highlighting/zsh-syntax-highlighting.plugin.zsh ]] && plugins+=(zsh-syntax-highlighting)
              fi
              source ${'$'}ZSH/oh-my-zsh.sh
              # This phone has no git; stop the theme from trying it on every prompt.
              (( ${'$'}+commands[git] )) || __git_prompt_git() { return 1 }
            fi
            """.trimIndent() + "\n"
        )
        return home
    }

    val isArm64 get() = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
}
