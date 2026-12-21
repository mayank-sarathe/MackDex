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

    const val LAUNCH = "ENV=$RC HOME=$DIR TERM=xterm-256color exec sh -i"

    /** Programs that get a wrapper (the ones missing on a device are skipped). */
    private val wrapped = listOf(
        "reboot", "poweroff", "shutdown", "halt", "svc", "pm", "cmd", "settings", "setprop", "wm", "sm", "input", "am",
        "dd", "rm", "vdc", "stop", "start", "killall", "pkill"
    )

    private val wrapper = """
        #!/system/bin/sh
        n=${'$'}{0##*/}
        bin=/system/bin/${'$'}n; [ -x "${'$'}bin" ] || bin=/system/xbin/${'$'}n
        [ -n "${'$'}MDX_PORT" ] && [ -n "${'$'}MDX_TOKEN" ] || { echo "mackshell: cannot reach MackDex to confirm ${'$'}n; not run." >&2; exit 126; }
        cmd="${'$'}n"; for a in "${'$'}@"; do cmd="${'$'}cmd ${'$'}a"; done
        len=${'$'}(printf %s "${'$'}cmd" | wc -c); len=${'$'}{len##* }
        r=${'$'}(printf '%s ask - %s\n%s' "${'$'}MDX_TOKEN" "${'$'}len" "${'$'}cmd" | nc 127.0.0.1 "${'$'}MDX_PORT" 2>/dev/null)
        [ "${'$'}r" = OK ] || { echo "mackshell: ${'$'}n was not confirmed; not run." >&2; exit 126; }
        exec "${'$'}bin" "${'$'}@"
    """.trimIndent() + "\n"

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

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Writes the wrappers and the startup file (owned by the shell user, readable only by it). */
    fun prepare(port: Int, token: String) {
        val script = "mkdir -p $DIR/bin && chmod 700 $DIR $DIR/bin && rm -f $DIR/bin/* && " +
            "printf '%s' ${q(wrapper)} > $DIR/wrap && chmod 700 $DIR/wrap && " +
            "for n in ${wrapped.joinToString(" ")}; do " +
            "if [ -x /system/bin/${'$'}n ] || [ -x /system/xbin/${'$'}n ]; then cp $DIR/wrap $DIR/bin/${'$'}n; chmod 700 $DIR/bin/${'$'}n; fi; done && " +
            "printf '%s' ${q(rc(port, token))} > $RC && chmod 600 $RC"
        val out = AdbShell.run(script, 10_000)
        if (!out.exitOk) throw java.io.IOException("could not prepare the shell")
    }
}
