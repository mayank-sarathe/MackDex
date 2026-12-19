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
    fun binary(context: Context): File? =
        File(context.applicationInfo.nativeLibraryDir, "libzsh.so").takeIf { it.canExecute() }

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
            alias ll='ls -la'
            alias la='ls -A'
            alias ..='cd ..'
            alias ...='cd ../..'
            [ -f ${'$'}HOME/.zshrc.local ] && . ${'$'}HOME/.zshrc.local
            """.trimIndent() + "\n"
        )
        return home
    }

    val isArm64 get() = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
}
