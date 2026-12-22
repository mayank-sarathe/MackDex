#!/usr/bin/env bash
# Builds zsh 5.9 for Android arm64 (static ncurses, modules built in) and stages it for MackDex.
# Usage: ARCH=arm64|arm|x86_64 tools/zsh/build.sh <work dir>   (sources must be unpacked in <work>/ncurses-src/ncurses-6.5
#                                         and <work>/zsh-src/zsh-5.9; see docs/ZSH.md)
set -euo pipefail
WORK=${1:?work dir}
NDK=${ANDROID_NDK:-$HOME/Android/Sdk/ndk/27.2.12479018}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
API=30
ARCH=${ARCH:-arm64}
case $ARCH in
  arm64)  HOST=aarch64-linux-android;   CLANG=aarch64-linux-android$API-clang;  ABI=arm64-v8a;;
  arm)    HOST=arm-linux-androideabi;   CLANG=armv7a-linux-androideabi$API-clang; ABI=armeabi-v7a;;
  x86_64) HOST=x86_64-linux-android;    CLANG=x86_64-linux-android$API-clang;   ABI=x86_64;;
  *) echo "unknown ARCH $ARCH" >&2; exit 2;;
esac
export CC=$TC/bin/$CLANG AR=$TC/bin/llvm-ar RANLIB=$TC/bin/llvm-ranlib STRIP=$TC/bin/llvm-strip
PREFIX=$WORK/prefix-$ARCH
# Where MackDex unpacks zsh's function files at run time (see ZshSetup.kt).
DATA=/data/data/io.github.mackdex/files/zsh
mkdir -p "$PREFIX"

echo "== ncurses (static, terminfo entries compiled in)"
mkdir -p "$WORK/ncurses-build-$ARCH" && cd "$WORK/ncurses-build-$ARCH"
"$WORK/ncurses-src/ncurses-6.5/configure" --host=$HOST --prefix="$PREFIX" \
  --without-shared --with-normal --without-debug --without-cxx --without-cxx-binding --without-ada \
  --without-progs --without-tests --without-manpages --disable-database --with-fallbacks=xterm-256color,xterm,dumb,vt100,linux \
  --enable-widec --without-gpm --disable-stripping --with-termlib >/dev/null
make -j8 >/dev/null && make install >/dev/null

echo "== zsh"
mkdir -p "$WORK/zsh-build-$ARCH" && cd "$WORK/zsh-build-$ARCH"
export CPPFLAGS="-I$PREFIX/include -I$PREFIX/include/ncursesw" LDFLAGS="-L$PREFIX/lib -static-libstdc++"
export LIBS="-ltinfow"
"$WORK/zsh-src/zsh-5.9/configure" --host=$HOST --prefix="$DATA" \
  --disable-dynamic --disable-gdbm --disable-pcre --disable-cap --disable-locale \
  --enable-function-subdirs --with-tcsetpgrp \
  zsh_cv_sys_dynamic_clash_ok=yes zsh_cv_sys_dynamic_rtld_global=no \
  zsh_cv_sys_dynamic_execsyms=no zsh_cv_sys_dynamic_strip_exe=no zsh_cv_sys_dynamic_strip_lib=no \
  zsh_cv_shared_environ=no zsh_cv_func_dlsym_needs_underscore=no
# Modules other than the defaults are left out when dynamic loading is off; link the useful ones in.
for m in stat files mathfunc regex system zpty mapfile zselect param/private nearcolor watch clone; do
  sed -i "s|^\(name=zsh/$m modfile=[^ ]* \)link=no auto=yes load=no|\1link=static auto=yes load=yes|" config.modules
done
make prep >/dev/null 2>&1 || true
make -j8
$STRIP -o "$WORK/zsh.stripped.$ARCH" Src/zsh   # install as app/src/main/jniLibs/$ABI/libzsh.so
make install.fns DESTDIR="$WORK/stage-$ARCH" >/dev/null 2>&1 || true
echo done
