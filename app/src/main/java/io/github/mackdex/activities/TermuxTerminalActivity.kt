package io.github.mackdex.activities

/**
 * A full Termux shell in a MackDex tab. A separate, non-exported activity so no other app can ask for it;
 * the shell starts only after the password typed in the terminal (see TerminalActivity.openTermuxSession).
 */
class TermuxTerminalActivity : TerminalActivity() {
    override val termux = true
}
