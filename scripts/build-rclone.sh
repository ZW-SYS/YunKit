#!/usr/bin/env bash
# Builds the rclone binaries YunKit ships as lib/<abi>/librclone.so (1.5.0 网盘 / 定时同步).
# rclone is MIT licensed (https://rclone.org). We add one file, yunkit_dns.go: Android has no /etc/resolv.conf,
# so the app passes the system DNS servers in YUNKIT_DNS.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
VER=${RCLONE_VERSION:-v1.76.1}
W=${WORK:-/tmp/yk-rclone}
mkdir -p "$W" && cd "$W"
command -v go >/dev/null || { echo "need Go >= 1.26 in PATH" >&2; exit 1; }
[ -d src ] || git clone -q --depth 1 --branch "$VER" https://github.com/rclone/rclone.git src
cp "$ROOT/scripts/rclone/yunkit_dns.go" src/
cd src
LD="-s -w -X github.com/rclone/rclone/fs.Version=$VER-yunkit"
# arm64: GOOS=android (internal linking, no NDK needed)
GOOS=android GOARCH=arm64 CGO_ENABLED=0 go build -trimpath -tags noselfupdate -ldflags "$LD" -o "$W/arm64.so" .
# 32-bit ARM: android/arm needs cgo, so use a static linux/arm build (runs fine on Android; Go reads /system/etc/security/cacerts)
GOOS=linux GOARCH=arm GOARM=7 CGO_ENABLED=0 go build -trimpath -tags noselfupdate -ldflags "$LD" -o "$W/armv7.so" .
mkdir -p "$ROOT/app/src/main/jniLibs/arm64-v8a" "$ROOT/app/src/main/jniLibs/armeabi-v7a"
cp "$W/arm64.so" "$ROOT/app/src/main/jniLibs/arm64-v8a/librclone.so"
cp "$W/armv7.so" "$ROOT/app/src/main/jniLibs/armeabi-v7a/librclone.so"
ls -la "$ROOT/app/src/main/jniLibs"/*/
