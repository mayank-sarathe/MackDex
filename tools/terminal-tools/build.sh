#!/bin/bash
# Rebuilds libjq.so and libless.so for app/src/main/jniLibs/<abi> from the unmodified upstream source.
# Usage: ARCH=arm64|arm|x86_64 tools/terminal-tools/build.sh   (run in the folder holding the two tarballs)
# Needs the Android NDK (set NDK) and the two source tarballs in the current folder:
#   jq-1.7.1.tar.gz   sha256 478c9ca129fd2e3443fe27314b455e211e0d8c60bc8ff7df703873deeee580c2  (github.com/jqlang/jq/releases)
#   less-668.tar.gz   sha256 2819f55564d86d542abbecafd82ff61e819a3eec967faa36cd3e68f1596a44b8  (greenwoodsoftware.com/less)
set -e
ARCH=${ARCH:-arm64}
NDK=${NDK:-$HOME/Android/Sdk/ndk/27.2.12479018}
TC=$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)
HERE=$(cd "$(dirname "$0")" && pwd); OUT=${OUT:-$PWD/out-$ARCH}; mkdir -p "$OUT"; W=$(mktemp -d)
ARCH=${ARCH:-arm64}
case $ARCH in
  arm64)  HOST=aarch64-linux-android; CLANG=aarch64-linux-android30-clang;;
  arm)    HOST=arm-linux-androideabi; CLANG=armv7a-linux-androideabi30-clang;;
  x86_64) HOST=x86_64-linux-android;  CLANG=x86_64-linux-android30-clang;;
  *) echo "unknown ARCH $ARCH" >&2; exit 2;;
esac
export CC="$TC/$CLANG"
sha256sum -c <<SUMS
478c9ca129fd2e3443fe27314b455e211e0d8c60bc8ff7df703873deeee580c2  jq-1.7.1.tar.gz
2819f55564d86d542abbecafd82ff61e819a3eec967faa36cd3e68f1596a44b8  less-668.tar.gz
SUMS
# jq, with Oniguruma built in; the program itself is linked dynamically against Android's own libc.
tar -xzf jq-1.7.1.tar.gz -C "$W"; ( cd "$W/jq-1.7.1" && ./configure --host=$HOST --disable-docs --disable-maintainer-mode \
  --with-oniguruma=builtin --disable-shared --enable-static CFLAGS=-Os && make -j8 ) && "$TC/llvm-strip" -o "$OUT/libjq.so" "$W/jq-1.7.1/jq"
# less, linked with MackDex's tiny xterm termcap (Android has none).
mkdir "$W/shim"; cp "$HERE/termcap.c" "$HERE/termcap.h" "$W/shim/"
"$CC" -Os -c "$W/shim/termcap.c" -o "$W/shim/termcap.o"; "$TC/llvm-ar" rcs "$W/shim/libtermcap.a" "$W/shim/termcap.o"
tar -xzf less-668.tar.gz -C "$W"; ( cd "$W/less-668" && ./configure --host=$HOST --with-regex=posix CFLAGS=-Os \
  CPPFLAGS="-I$W/shim" LDFLAGS="-L$W/shim" && make -j8 less ) && "$TC/llvm-strip" -o "$OUT/libless.so" "$W/less-668/less"
ls -la "$OUT"
