#!/bin/sh
# Starts the Shizuku server on the tablet connected over USB. Needed after every reboot.
set -e
dir=$(adb shell pm path moe.shizuku.privileged.api | tr -d '\r' | head -1 | sed 's/package://; s#/base.apk##')
[ -n "$dir" ] || { echo "Shizuku is not installed on the connected device" >&2; exit 1; }
adb shell "$dir/lib/arm64/libshizuku.so"
