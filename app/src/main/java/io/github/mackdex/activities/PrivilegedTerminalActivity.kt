package io.github.mackdex.activities

/**
 * MackShell: the terminal window whose shell runs as the shell user, through the helper. It is a
 * separate, non-exported activity so no other app can ask for it, and it opens only after the
 * confirmation described in ShellGate.
 */
class PrivilegedTerminalActivity : TerminalActivity() {
    override val privileged = true
}
