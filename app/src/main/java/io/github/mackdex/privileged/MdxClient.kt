package io.github.mackdex.privileged

/**
 * The `sudo` / `mdx` side that lives inside the terminal's shell. The password is typed in the terminal
 * itself, hidden, like Linux; it goes to MackDex over the loopback socket (never on a command line) and is
 * checked there. In the snippets below a section sign stands for a dollar sign, so Kotlin leaves them alone.
 */
object MdxClient {
    private fun d(s: String) = s.replace('§', '$')

    /** Plain-sh helpers (also pasted into the MackShell wrapper programs): ask MackDex, read a hidden line, get authorised. */
    val SH_AUTH = d("""
        _nl='
'
        _mdx_raw() { _l=§(printf %s "§2" | wc -c); _l=§{_l##* }; printf '%s %s - %s\n%s' "§MDX_TOKEN" "§1" "§_l" "§2" | nc 127.0.0.1 "§MDX_PORT" 2>/dev/null; }
        # One line typed without echo; a star is shown for each key, so you can see it is being taken. Backspace works.
        _mdx_read() {
          printf '%s' "§1" >/dev/tty; _s=§(stty -g </dev/tty 2>/dev/null); stty -echo -icanon -isig min 1 time 0 </dev/tty 2>/dev/null
          _mdx_in=; _rc=0; _cr=§(printf '\r'); _bs=§(printf '\177'); _bs2=§(printf '\010'); _c3=§(printf '\003'); _c4=§(printf '\004'); _es=§(printf '\033')
          while :; do
            _ch=§(dd bs=1 count=1 </dev/tty 2>/dev/null; echo x); _ch=§{_ch%x}
            case "§_ch" in
              "") _rc=1; break;;
              "§_nl"|"§_cr") break;;
              "§_c3"|"§_c4") _rc=1; break;;
              "§_bs"|"§_bs2") if [ -n "§_mdx_in" ]; then _mdx_in=§{_mdx_in%?}; printf '\b \b' >/dev/tty; fi;;
              "§_es") _k=§(dd bs=1 count=1 </dev/tty 2>/dev/null; echo x); _k=§{_k%x}
                      case "§_k" in "["|"O") while :; do _k=§(dd bs=1 count=1 </dev/tty 2>/dev/null; echo x); _k=§{_k%x}
                        case "§_k" in [@-~]|"") break;; esac; done;; esac;;
              *) if [ §{#_mdx_in} -lt 256 ]; then _mdx_in="§_mdx_in§_ch"; printf '*' >/dev/tty; fi;;
            esac
          done
          stty "§_s" </dev/tty 2>/dev/null || stty echo icanon isig </dev/tty 2>/dev/null; printf '\n' >/dev/tty; return §_rc
        }
        _mdx_auth() {
          _c=§1; _nv=need; _av=authpw
          [ "§2" = tx ] && { _nv=txneed; _av=txauth; }
          [ -n "§MDX_PORT" ] && [ -n "§MDX_TOKEN" ] || { echo "sudo: cannot reach MackDex." >&2; return 1; }
          _r=§(_mdx_raw "§_nv" "§_c")
          case §_r in
            OK) return 0;;
            SET)
              echo "MackShell has no password yet. Create one (6 or more characters; kept only as a salted hash)." >&2
              _mdx_read "New password: " || return 1; _p1=§_mdx_in
              _mdx_read "Retype new password: " || return 1; _p2=§_mdx_in
              if [ "§_p1" != "§_p2" ] || [ §{#_p1} -lt 6 ]; then echo "sudo: the passwords differ or are too short; nothing was run." >&2; return 1; fi
              [ "§(_mdx_raw setpw "§_p1")" = OK ] || { echo "sudo: could not set the password." >&2; return 1; }
              _r=§(_mdx_raw "§_av" "§_p1§_nl§_c"); _p1=; _p2=
              [ "§_r" = OK ]; return;;
            PW) ;;
            *) echo "sudo: cannot reach MackDex." >&2; return 1;;
          esac
          _i=0
          while [ §_i -lt 3 ]; do
            _i=§((_i+1))
            _mdx_read "[sudo] password for §{USER:-shell}: " || return 1
            _r=§(_mdx_raw "§_av" "§_mdx_in§_nl§_c"); _mdx_in=
            [ "§_r" = OK ] && return 0
            echo "§{_r#NO }" >&2
            case §_r in *wait*) return 1;; esac
          done
          echo "sudo: 3 incorrect password attempts" >&2; return 1
        }
        _mdx_approve() {
          [ "§(_mdx_raw need x)" = SET ] && { echo "mdx: set a password first (mdx passwd)." >&2; return 1; }
          _r=§(_mdx_raw bpend "")
          case "§_r" in ""|NONE*) echo "mdx: nothing is waiting for approval." >&2; return 1;; esac
          _d=§{_r%%§_nl*}; _cmd=§{_r#*§_nl}
          echo "Termux wants to run this at shell level:" >&2; echo "  §_cmd" >&2
          [ "§_d" = D ] && echo "It is a dangerous command." >&2
          _i=0
          while [ §_i -lt 3 ]; do
            _i=§((_i+1))
            _mdx_read "[sudo] password for §{USER:-shell} (Ctrl+C denies): " || { _mdx_raw bdeny "" >/dev/null; echo "mdx: denied." >&2; return 1; }
            _r=§(_mdx_raw bauth "§_mdx_in§_nl§_cmd"); _mdx_in=
            [ "§_r" = OK ] && { echo "mdx: approved." >&2; return 0; }
            echo "§{_r#NO }" >&2
            case §_r in *wait*) return 1;; esac
          done
          _mdx_raw bdeny "" >/dev/null; echo "mdx: 3 incorrect password attempts; denied." >&2; return 1
        }
        _mdx_passwd() {
          [ "§(_mdx_raw need x)" = SET ] && { _mdx_auth "mdx passwd"; return; }
          _mdx_read "Current password: " || return 1; _o=§_mdx_in
          _mdx_read "New password: " || return 1; _n1=§_mdx_in
          _mdx_read "Retype new password: " || return 1; _n2=§_mdx_in
          if [ "§_n1" != "§_n2" ] || [ §{#_n1} -lt 6 ]; then echo "mdx: the passwords differ or are shorter than 6 characters." >&2; _o=; _n1=; _n2=; return 1; fi
          _r=§(_mdx_raw chpw "§_o§_nl§_n1"); _o=; _n1=; _n2=
          if [ "§_r" = OK ]; then echo "mdx: password changed." >&2; else echo "mdx: §{_r#NO }" >&2; return 1; fi
        }
    """.trimIndent())

    /** For Android's own sh (mksh), used where the bundled zsh is not available. */
    val MKSH = SH_AUTH + "\n" + d("""
        _mdx_q() { for a in "§@"; do case §a in ''|*[!A-Za-z0-9_./:=@%+,-]*) printf " '%s'" "§(printf %s "§a" | sed "s/'/'\\\\''/g")";; *) printf ' %s' "§a";; esac; done; }
        _mdx_call() {
          [ -n "§MDX_PORT" ] || { echo "mdx: not available in this window" >&2; return 127; }
          _v=§1; shift
          set +m   # no "[1] 1234" job lines
          _c=§(_mdx_q "§@"); _c=§{_c# }
          if [ "§_v" = run ]; then _mdx_auth "§_c" || { set -m; return 1; }; fi
          if [ "§_v" = tx ]; then _mdx_auth "§_c" tx || { set -m; return 1; }; fi
          _ef=§{TMPDIR:-/data/local/tmp}/.mdx-exit.§§.§RANDOM.§(cut -d" " -f1 /proc/self/stat)
          _ff=§_ef.in
          : > §_ef; rm -f §_ff; mkfifo §_ff
          _l=§(printf %s "§_c" | wc -c); _l=§{_l##* }
          { nc 127.0.0.1 "§MDX_PORT" < §_ff & } 2>/dev/null
          _p=§!
          trap 'kill §_p 2>/dev/null' INT
          exec 3> §_ff
          printf '%s %s %s %s\n%s' "§MDX_TOKEN" "§_v" "§_ef" "§_l" "§_c" >&3
          wait §_p
          exec 3>&-
          trap - INT
          set -m
          _r=§(cat §_ef 2>/dev/null); rm -f §_ef §_ff
          return §{_r:-1}
        }
        _mdx_help() { echo "usage: §1 <command>   run at shell level (asks for your password)" >&2; echo "       §1 -k          forget the password (ask again)" >&2; echo "       §1 -i          open MackShell" >&2; echo "       §1 passwd      set or change the password" >&2; echo "       §1 log [-a] [-n N] [word]   show what ran at shell level" >&2; }
        sudo() { case §1 in -k) _mdx_call forget;; -i|-s) _mdx_call shell;; -h|--help|'') _mdx_help sudo; return 2;; --) shift; _mdx_call run "§@";; *) _mdx_call run "§@";; esac; }
        _mdx_abs() { case "§1" in /*) printf %s "§1";; *) printf %s "§PWD/§1";; esac; }
        tx() { case §1 in --put) shift; [ §# -ge 1 ] || { echo "usage: tx --put FILE [NAME]" >&2; return 2; }; _f=§(_mdx_abs "§1"); shift; _mdx_call tx --put "§_f" "§@";; --get) shift; [ §# -ge 1 ] || { echo "usage: tx --get NAME [DEST]" >&2; return 2; }; _n=§1; _d=§(_mdx_abs "§{2:-§_n}"); _mdx_call tx --get "§_n" "§_d";; --ls) _mdx_call tx --ls;; --setup|setup) _mdx_call txsetup;; -i|--shell|shell) _mdx_call txshell;; -h|--help|'') echo "usage: tx <command>   run it in Termux, output live (Ctrl+C stops it)" >&2; echo "       tx -i          open a full Termux session in a new window" >&2; echo "       tx --put FILE [NAME] | tx --get NAME [DEST] | tx --ls   exchange folder shared with Termux" >&2; echo "       tx --setup     check or finish the Termux setup" >&2; return 2;; --) shift; _mdx_call tx "§@";; *) _mdx_call tx "§@";; esac; }
        mdx() { case §1 in log) shift; _mdx_call log "§@";; -k|forget) _mdx_call forget;; -i|shell) _mdx_call shell;; passwd) _mdx_passwd;; approve) _mdx_approve;; deny) _mdx_raw bdeny "" >/dev/null;; -h|--help|help|'') _mdx_help mdx; return 2;; run) shift; _mdx_call run "§@";; *) _mdx_call run "§@";; esac; }
    """.trimIndent()) + "\n"

    /** zsh version of the helpers (the normal terminal and MackShell both load it). */
    val ZSH_AUTH = d("""
        _mdx_raw() {
          local len; len=§(printf %s "§2" | LC_ALL=C wc -c); len=§{len//[^0-9]/}
          printf '%s %s - %s\n%s' §MDX_TOKEN §1 §len "§2" | nc 127.0.0.1 §MDX_PORT 2>/dev/null
        }
        _mdx_read() {
          _mdx_in=; local ch k
          print -rn -- "§1" > /dev/tty 2>/dev/null || print -rnu2 -- "§1"
          while true; do
            read -rsk1 ch < /dev/tty 2>/dev/null || { print > /dev/tty 2>/dev/null; return 1 }
            case §ch in
              §'\n'|§'\r') break;;
              §'\003'|§'\004') print > /dev/tty 2>/dev/null; return 1;;
              §'\177'|§'\b') if [[ -n §_mdx_in ]]; then _mdx_in=§{_mdx_in%?}; print -rn -- §'\b \b' > /dev/tty 2>/dev/null; fi;;
              §'\033') read -rsk1 -t 0.05 k < /dev/tty 2>/dev/null
                       if [[ §k == '[' || §k == O ]]; then while read -rsk1 -t 0.05 k < /dev/tty 2>/dev/null; do [[ §k == [@-~] ]] && break; done; fi;;
              *) if (( §#_mdx_in < 256 )); then _mdx_in+=§ch; print -rn -- '*' > /dev/tty 2>/dev/null; fi;;
            esac
          done
          print > /dev/tty 2>/dev/null
          return 0
        }
        _mdx_auth() {
          local cmd=§1 r pw pw2 i nv=need av=authpw
          [[ "§2" == tx ]] && { nv=txneed; av=txauth; }
          [[ -n §MDX_PORT && -n §MDX_TOKEN ]] || { print -u2 "sudo: cannot reach MackDex."; return 1 }
          r=§(_mdx_raw "§nv" "§cmd")
          case §r in
            OK) return 0;;
            SET)
              print -u2 "MackShell has no password yet. Create one (6 or more characters; kept only as a salted hash)."
              _mdx_read "New password: " || return 1; pw=§_mdx_in
              _mdx_read "Retype new password: " || return 1; pw2=§_mdx_in
              if [[ §pw != §pw2 || §{#pw} -lt 6 ]]; then print -u2 "sudo: the passwords differ or are too short; nothing was run."; return 1; fi
              [[ §(_mdx_raw setpw "§pw") == OK ]] || { print -u2 "sudo: could not set the password."; return 1 }
              r=§(_mdx_raw "§av" "§pw"§'\n'"§cmd"); pw=; pw2=
              [[ §r == OK ]]; return;;
            PW) ;;
            *) print -u2 "sudo: cannot reach MackDex."; return 1;;
          esac
          for i in 1 2 3; do
            _mdx_read "[sudo] password for §{USER:-shell}: " || return 1
            r=§(_mdx_raw "§av" "§_mdx_in"§'\n'"§cmd"); _mdx_in=
            [[ §r == OK ]] && return 0
            print -u2 "§{r#NO }"
            [[ §r == *wait* ]] && return 1
          done
          print -u2 "sudo: 3 incorrect password attempts"; return 1
        }
        _mdx_approve() {
          local r cmd d i
          [[ §(_mdx_raw need x) == SET ]] && { print -u2 "mdx: set a password first (mdx passwd)."; return 1 }
          r=§(_mdx_raw bpend "")
          [[ -z §r || §r == NONE* ]] && { print -u2 "mdx: nothing is waiting for approval."; return 1 }
          d=§{r%%§'\n'*}; cmd=§{r#*§'\n'}
          print -u2 "Termux wants to run this at shell level:"; print -u2 -r -- "  §cmd"
          [[ §d == D ]] && print -u2 "It is a dangerous command."
          for i in 1 2 3; do
            _mdx_read "[sudo] password for §{USER:-shell} (Ctrl+C denies): " || { _mdx_raw bdeny "" >/dev/null; print -u2 "mdx: denied."; return 1 }
            r=§(_mdx_raw bauth "§_mdx_in"§'\n'"§cmd"); _mdx_in=
            [[ §r == OK ]] && { print -u2 "mdx: approved."; return 0 }
            print -u2 "§{r#NO }"; [[ §r == *wait* ]] && return 1
          done
          _mdx_raw bdeny "" >/dev/null; print -u2 "mdx: 3 incorrect password attempts; denied."; return 1
        }
        _mdx_passwd() {
          local o n1 n2 r
          [[ §(_mdx_raw need x) == SET ]] && { _mdx_auth "mdx passwd"; return }
          _mdx_read "Current password: " || return 1; o=§_mdx_in
          _mdx_read "New password: " || return 1; n1=§_mdx_in
          _mdx_read "Retype new password: " || return 1; n2=§_mdx_in
          if [[ §n1 != §n2 || §{#n1} -lt 6 ]]; then print -u2 "mdx: the passwords differ or are shorter than 6 characters."; return 1; fi
          r=§(_mdx_raw chpw "§o"§'\n'"§n1"); o=; n1=; n2=
          if [[ §r == OK ]]; then print -u2 "mdx: password changed."; else print -u2 "mdx: §{r#NO }"; return 1; fi
        }
    """.trimIndent()) + "\n"
}
