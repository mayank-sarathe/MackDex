package io.github.mackdex.privileged

/** The `sudo` / `mdx` commands for Android's own sh (mksh), used where the bundled zsh is not available. */
object MdxClient {
    val MKSH = """
        _mdx_q() { for a in "${'$'}@"; do case ${'$'}a in ''|*[!A-Za-z0-9_./:=@%+,-]*) printf " '%s'" "${'$'}(printf %s "${'$'}a" | sed "s/'/'\\\\''/g")";; *) printf ' %s' "${'$'}a";; esac; done; }
        _mdx_call() {
          [ -n "${'$'}MDX_PORT" ] || { echo "mdx: not available in this window" >&2; return 127; }
          _v=${'$'}1; shift
          set +m   # no "[1] 1234" job lines
          _c=${'$'}(_mdx_q "${'$'}@"); _c=${'$'}{_c# }
          _ef=${'$'}{TMPDIR:-/data/local/tmp}/.mdx-exit.${'$'}${'$'}.${'$'}RANDOM
          _ff=${'$'}_ef.in
          : > ${'$'}_ef; rm -f ${'$'}_ff; mkfifo ${'$'}_ff
          _l=${'$'}(printf %s "${'$'}_c" | wc -c); _l=${'$'}{_l##* }
          [ "${'$'}_v" = run ] && echo "[sudo] waiting for your confirmation in MackDex..." >&2
          { nc 127.0.0.1 "${'$'}MDX_PORT" < ${'$'}_ff & } 2>/dev/null
          _p=${'$'}!
          trap 'kill ${'$'}_p 2>/dev/null' INT
          exec 3> ${'$'}_ff
          printf '%s %s %s %s\n%s' "${'$'}MDX_TOKEN" "${'$'}_v" "${'$'}_ef" "${'$'}_l" "${'$'}_c" >&3
          wait ${'$'}_p
          exec 3>&-
          trap - INT
          set -m
          _r=${'$'}(cat ${'$'}_ef 2>/dev/null); rm -f ${'$'}_ef ${'$'}_ff
          return ${'$'}{_r:-1}
        }
        _mdx_help() { echo "usage: ${'$'}1 <command>   run at shell level (asks you first)" >&2; echo "       ${'$'}1 -k          forget the confirmation" >&2; echo "       ${'$'}1 -i          open MackShell" >&2; echo "       ${'$'}1 log [-a] [-n N] [word]   show what ran at shell level" >&2; }
        sudo() { case ${'$'}1 in -k) _mdx_call forget;; -i|-s) _mdx_call shell;; -h|--help|'') _mdx_help sudo; return 2;; --) shift; _mdx_call run "${'$'}@";; *) _mdx_call run "${'$'}@";; esac; }
        mdx() { case ${'$'}1 in log) shift; _mdx_call log "${'$'}@";; -k|forget) _mdx_call forget;; -i|shell) _mdx_call shell;; -h|--help|help|'') _mdx_help mdx; return 2;; run) shift; _mdx_call run "${'$'}@";; *) _mdx_call run "${'$'}@";; esac; }
    """.trimIndent() + "\n"
}
