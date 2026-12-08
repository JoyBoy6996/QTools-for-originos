#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
UPSTREAM=b15ed3ca1132d520c8d67e94a7e6da0540887308
BUILD="$(mktemp -d)"
trap 'rm -rf "$BUILD"' EXIT
git -C "$BUILD" init -q
git -C "$BUILD" remote add origin https://github.com/Xnick417x/hatchzip-android.git
git -C "$BUILD" fetch --depth 1 origin "$UPSTREAM"
git -C "$BUILD" checkout --detach FETCH_HEAD
test "$(git -C "$BUILD" rev-parse HEAD)" = "$UPSTREAM"
mkdir -p "$BUILD/crates/android/src/bin"
cp "$ROOT/rust/qtools-hatch-worker.rs" "$BUILD/crates/android/src/bin/qtools-hatch-worker.rs"
cd "$BUILD"
rustup toolchain install 1.95.0 --profile minimal
rustup target add --toolchain 1.95.0 aarch64-linux-android
cargo +1.95.0 test --locked -p hatchzip-core -p hatchzip-driver --lib
cargo +1.95.0 build --locked -p hatchzip-android --bin qtools-hatch-worker
python3 "$ROOT/tests/hatchzip-worker-test.py" "$BUILD/target/debug/qtools-hatch-worker"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
test -n "$SDK"
NDK="$SDK/ndk/29.0.14206865"
if [ ! -d "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin" ]; then sdkmanager "ndk;29.0.14206865"; fi
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$BIN/aarch64-linux-android30-clang"
export CC_aarch64_linux_android="$BIN/aarch64-linux-android30-clang"
export CXX_aarch64_linux_android="$BIN/aarch64-linux-android30-clang++"
export AR_aarch64_linux_android="$BIN/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
cargo +1.95.0 build --locked --release --target aarch64-linux-android -p hatchzip-android --bin qtools-hatch-worker
OUT="$ROOT/generated/android/app/src/main/assets/hatchzip"
mkdir -p "$OUT"
cp "$BUILD/target/aarch64-linux-android/release/qtools-hatch-worker" "$OUT/worker-arm64"
cp LICENSE-APACHE LICENSE-MIT "$OUT/"
printf "%s\n" "$UPSTREAM" > "$OUT/upstream.txt"
"$BIN/llvm-readelf" -h "$OUT/worker-arm64" | grep -q AArch64
"$BIN/llvm-readelf" -lW "$OUT/worker-arm64" > "$BUILD/segments.txt"
python3 - "$BUILD/segments.txt" <<'PY'
from pathlib import Path
import sys
loads = [line.split() for line in Path(sys.argv[1]).read_text().splitlines() if line.lstrip().startswith('LOAD ')]
assert loads and all(int(row[-1], 16) >= 16384 for row in loads), 'Worker ELF alignment below 16 KiB'
PY
