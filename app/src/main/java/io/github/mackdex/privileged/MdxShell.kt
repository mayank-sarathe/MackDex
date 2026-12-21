package io.github.mackdex.privileged

/**
 * What MackShell starts: Android's own sh, run by the debug daemon, with a small startup file that
 * sets the prompt and puts a speed bump in front of the commands that power the device off or
 * restart it (a typo should not be able to do that; `command reboot` still does it on purpose).
 */
object MdxShell {
    private const val DIR = "/data/local/tmp/mdx"
    private const val RC = "$DIR/mkshrc"

    val LAUNCH = "ENV=$RC HOME=$DIR TERM=xterm-256color exec sh -i"

    private val rc = """
        PS1='mackshell:${'$'}PWD \${'$'} '
        HISTFILE=$DIR/.history
        HISTSIZE=2000
        set -o emacs
        _mdx_guard() { echo "mackshell: '${'$'}1' would power off, restart or erase this device." >&2; echo "mackshell: if you mean it, run:  command ${'$'}*" >&2; return 1; }
        alias reboot='_mdx_guard reboot #'
        alias poweroff='_mdx_guard poweroff #'
        alias shutdown='_mdx_guard shutdown #'
        alias halt='_mdx_guard halt #'
        svc() { case "${'$'}1 ${'$'}2" in "power reboot"|"power shutdown") _mdx_guard svc "${'$'}@" ;; *) command svc "${'$'}@" ;; esac; }
        alias ll='ls -la'
        cd ${'$'}HOME 2>/dev/null
        echo "MackShell - shell-level access (uid 2000). Everything here is logged. Type exit to leave."
    """.trimIndent() + "\n"

    /** Writes the startup file (owned by the shell user, readable only by it). */
    fun prepare() {
        val quoted = "'" + rc.replace("'", "'\\''") + "'"
        val out = AdbShell.run("mkdir -p $DIR && chmod 700 $DIR && printf '%s' $quoted > $RC && chmod 600 $RC", 8_000)
        if (!out.exitOk) throw java.io.IOException("could not prepare the shell")
    }
}
