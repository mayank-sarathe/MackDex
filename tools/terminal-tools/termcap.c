/* A tiny termcap for MackDex's terminal, which is always xterm-256color. Only what `less` asks for. */
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <unistd.h>
#include <sys/ioctl.h>

static const struct { const char *k, *v; } caps[] = {
  {"cl", "\033[H\033[2J"}, {"cd", "\033[J"}, {"ce", "\033[K"}, {"cr", "\r"}, {"ho", "\033[H"},
  {"so", "\033[7m"}, {"se", "\033[27m"}, {"us", "\033[4m"}, {"ue", "\033[24m"}, {"md", "\033[1m"}, {"me", "\033[0m"},
  {"mr", "\033[7m"}, {"mb", "\033[5m"}, {"mh", "\033[2m"}, {"ZH", "\033[3m"}, {"ZR", "\033[23m"},
  {"ti", "\033[?1049h"}, {"te", "\033[?1049l"}, {"vs", "\033[?25h"}, {"ve", "\033[?25h"},
  {"sr", "\033M"}, {"al", "\033[L"}, {"dl", "\033[M"}, {"cs", "\033[%i%d;%dr"}, {"sf", "\n"},
  {"ks", "\033[?1h\033="}, {"ke", "\033[?1l\033>"},
  {"ku", "\033OA"}, {"kd", "\033OB"}, {"kr", "\033OC"}, {"kl", "\033OD"},
  {"kP", "\033[5~"}, {"kN", "\033[6~"}, {"kh", "\033OH"}, {"@7", "\033OF"}, {"kD", "\033[3~"}, {"kI", "\033[2~"},
  {"kb", "\177"}, {"bl", "\007"}, {"bc", "\b"}, {"cm", "\033[%i%d;%dH"}, {"le", "\b"}, {"nd", "\033[C"}, {"up", "\033[A"},
  {"ta", "\t"}, {"sc", "\0337"}, {"rc", "\0338"}, {"Co", NULL},
  {NULL, NULL}
};
char PC, *BC, *UP; short ospeed;
int tgetent(char *buf, const char *name) { (void)buf; (void)name; return 1; }
int tgetflag(const char *id) { return !strcmp(id, "am") || !strcmp(id, "xn") || !strcmp(id, "bs") || !strcmp(id, "km") || !strcmp(id, "ms"); }
int tgetnum(const char *id) {
  struct winsize w;
  if (!strcmp(id, "co")) return (ioctl(1, TIOCGWINSZ, &w) == 0 && w.ws_col) ? w.ws_col : 80;
  if (!strcmp(id, "li")) return (ioctl(1, TIOCGWINSZ, &w) == 0 && w.ws_row) ? w.ws_row : 24;
  if (!strcmp(id, "Co")) return 256;
  if (!strcmp(id, "sg") || !strcmp(id, "ug")) return 0;
  return -1;
}
char *tgetstr(const char *id, char **area) {
  for (int i = 0; caps[i].k; i++) if (!strcmp(caps[i].k, id) && caps[i].v) {
    size_t n = strlen(caps[i].v) + 1; char *p = *area; memcpy(p, caps[i].v, n); *area += n; return p;
  }
  return NULL;
}
char *tgoto(const char *cap, int col, int row) {
  static char out[64];
  if (!strncmp(cap, "\033[%i%d;%dH", 9) || !strncmp(cap, "\033[%i%d;%dr", 9)) {
    snprintf(out, sizeof out, "\033[%d;%d%c", row + 1, col + 1, cap[8] == 'r' ? 'r' : 'H');
    if (cap[8] == 'r') snprintf(out, sizeof out, "\033[%d;%dr", col + 1, row + 1);   /* cs: top;bottom */
    return out;
  }
  return (char *)cap;
}
int tputs(const char *str, int affcnt, int (*putc_fn)(int)) {
  (void)affcnt;
  while (*str) putc_fn((unsigned char)*str++);
  return 0;
}
