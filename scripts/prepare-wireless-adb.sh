#!/usr/bin/env bash
set -euo pipefail
ROOT="$1"
GENERATED="$2"
UPSTREAM=c849886ebc6d48e7b46d967e78a6bb65c90c3b74
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
git -C "$WORK" init -q
git -C "$WORK" fetch --depth=1 https://github.com/MuntashirAkon/libadb-android.git "$UPSTREAM"
git -C "$WORK" checkout -q --detach FETCH_HEAD
test "$(git -C "$WORK" rev-parse HEAD)" = "$UPSTREAM"
DEST="$GENERATED/android/app/src/main/java/io/github/muntashirakon/adb"
mkdir -p "$DEST"
cp -R "$WORK/libadb/src/main/java/io/github/muntashirakon/adb/." "$DEST/"
python3 "$ROOT/scripts/patch-wireless-adb.py" "$DEST"
LICENSE="$GENERATED/android/app/src/main/assets/licenses/libadb"
mkdir -p "$LICENSE"
cp "$WORK/COPYING" "$LICENSE/"
cp -R "$WORK/LICENSES/." "$LICENSE/"
printf '%s\n' "$UPSTREAM" > "$LICENSE/upstream.txt"
printf '%s\n' 'LibADB Android 3.1.1 (Apache-2.0 option); locally patched for bounded loopback sessions.' > "$LICENSE/QTools-modifications.txt"
