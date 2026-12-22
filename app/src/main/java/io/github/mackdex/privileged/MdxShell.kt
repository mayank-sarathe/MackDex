package io.github.mackdex.privileged

/**
 * What MackShell starts: Android's own sh, run by the debug daemon. In front of the commands that can
 * power the device off, restart it, erase or remove things, change settings or stop processes, it puts
 * small wrapper programs that ask MackDex first (the same question `sudo` asks); the wrapper runs the
 * real program only on a yes. The wrappers are found before the real programs, also behind `command`;
 * typing a full path such as /system/bin/reboot goes round them, the way `sudo -i` in Linux trusts you.
 */
object MdxShell {
    private const val DIR = "/data/local/tmp/mdx"
    private const val RC = "$DIR/mkshrc"

    private const val ZSH = "$DIR/zsh"

    /** The command the debug daemon runs: our zsh when the phone has one (it checks every typed line), else Android's sh. */
    fun launch(zsh: Boolean) =
        if (zsh) "ZDOTDIR=$DIR HOME=$DIR TERM=xterm-256color exec $ZSH -i"
        else "ENV=$RC HOME=$DIR TERM=xterm-256color exec sh -i"

    /** Programs that get a wrapper (the ones missing on a device are skipped). */
    private val wrapped = listOf(
        "reboot", "poweroff", "shutdown", "halt", "svc", "pm", "cmd", "settings", "setprop", "wm", "sm", "input", "am",
        "dd", "rm", "vdc", "stop", "start", "killall", "pkill"
    )

    private val wrapper = ("#!/system/bin/sh\n" + """
        n=§{0##*/}
        bin=/system/bin/§n; [ -x "§bin" ] || bin=/system/xbin/§n
    """.trimIndent() + "\n" + MdxClient.SH_AUTH + "\n" + """
        cmd="§n"; for a in "§@"; do cmd="§cmd §a"; done
        r=§(_mdx_raw ask "§cmd")
        case §r in PW|SET) _mdx_auth "§cmd" && r=§(_mdx_raw ask "§cmd");; esac
        [ "§r" = OK ] || { echo "mackshell: §n was not confirmed; not run." >&2; exit 126; }
        exec "§bin" "§@"
    """.trimIndent() + "\n").replace('§', '$')

    private fun rc(port: Int, token: String) = """
        export MDX_PORT=$port MDX_TOKEN=$token
        export PATH=$DIR/bin:/system/bin:/system/xbin:/vendor/bin
        PS1='mackshell:${'$'}PWD \${'$'} '
        HISTFILE=$DIR/.history
        HISTSIZE=2000
        set -o emacs
        alias ll='ls -la'
        cd ${'$'}HOME 2>/dev/null
        echo "MackShell - shell-level access (uid 2000). Sensitive commands ask you first; everything is logged. Type exit to leave."
    """.trimIndent() + "\n"

    /**
     * zsh calls TRAPDEBUG before each simple command with its text in ZSH_DEBUG_CMD; returning 2 drops the
     * command. When the text mentions a watched word (also behind a path, sh -c, xargs...), MackDex is asked
     * (verb "line"); a refusal, or no answer, drops it.
     */
    private fun zshrc(port: Int, token: String): String {
        val words = (wrapped + ShellGate.watchWords).toSortedSet().joinToString(" ")
        return """
        export MDX_PORT=$port MDX_TOKEN=$token
        export PATH=$DIR/bin:/system/bin:/system/xbin:/vendor/bin
        PS1='mackshell:%~ %# '
        HISTFILE=$DIR/.zhistory
        HISTSIZE=2000
        SAVEHIST=2000
        bindkey -e
        alias ll='ls -la'
        typeset -A _mdxw
        for _w in $words; do _mdxw[${'$'}_w]=1; done
        typeset -g _mdx_busy=
        _mdx_hit() { local w; for w in ${'$'}{(s: :)${'$'}{${'$'}{1//[\'\"\\]/}//[^A-Za-z0-9_.\/-]/ }}; do [[ -n ${'$'}{_mdxw[${'$'}{w:t}]} ]] && return 0; done; return 1 }
        ${MdxClient.ZSH_AUTH}
        _mdx_line() {
          local c=${'$'}1 r
          [[ -n ${'$'}MDX_PORT && -n ${'$'}MDX_TOKEN ]] || return 1
          r=${'$'}(_mdx_raw line "${'$'}c")
          case ${'$'}r in
            OK) return 0;;
            PW|SET) _mdx_auth "${'$'}c" || return 1; r=${'$'}(_mdx_raw line "${'$'}c"); [[ ${'$'}r == OK ]];;
            *) return 1;;
          esac
        }
        TRAPDEBUG() {
          [[ -n ${'$'}_mdx_busy ]] && return 0
          _mdx_hit "${'$'}ZSH_DEBUG_CMD" || return 0
          _mdx_busy=1
          if ! _mdx_line "${'$'}ZSH_DEBUG_CMD"; then print -u2 "mackshell: not confirmed; not run."; _mdx_busy=; return 2; fi
          _mdx_busy=
        }
        mdx() { [[ ${'$'}1 == passwd ]] && _mdx_passwd || print -u2 "mdx: here only 'mdx passwd' is available" }
        setopt debug_before_cmd
        cd ${'$'}HOME 2>/dev/null
        print "MackShell - shell-level access (uid 2000). Sensitive commands ask for your password; everything is logged. Type exit to leave."
        """.trimIndent() + "\n"
    }

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Writes the wrappers and the startup file (owned by the shell user, readable only by it). */
    fun prepare(port: Int, token: String, zshBinary: String?) {
        val script = "mkdir -p $DIR/bin && chmod 700 $DIR $DIR/bin && rm -f $DIR/bin/* && " +
            "printf '%s' ${q(wrapper)} > $DIR/wrap && chmod 700 $DIR/wrap && " +
            "for n in ${wrapped.joinToString(" ")}; do " +
            "if [ -x /system/bin/${'$'}n ] || [ -x /system/xbin/${'$'}n ]; then cp $DIR/wrap $DIR/bin/${'$'}n; chmod 700 $DIR/bin/${'$'}n; fi; done && " +
            "printf '%s' ${q(rc(port, token))} > $RC && chmod 600 $RC" +
            (if (zshBinary != null) " && cp ${q(zshBinary)} $ZSH.new && chmod 700 $ZSH.new && mv -f $ZSH.new $ZSH && printf '%s' ${q(zshrc(port, token))} > $DIR/.zshrc && chmod 600 $DIR/.zshrc" else "")
        val out = AdbShell.run(script, 10_000)
        if (!out.exitOk) throw java.io.IOException("could not prepare the shell")
    }
}
