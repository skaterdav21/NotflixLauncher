#!/usr/bin/env bash
# Quick check, minutes instead of a full build: code map, touchpoint guard, and the Kotlin compile.
# Used by the "Launcher: quick check" workflow and the ship workflows; runs locally too.
set -euo pipefail
cd "$(dirname "$0")/.."

base=$(cut -d' ' -f1 NUVIO_ONE_BASE)
git cat-file -e "$base^{commit}" 2>/dev/null || git fetch --depth=1 https://github.com/zoga2o3-ops/Nuvio-One.git "$base"
python3 scripts/gen_map.py --check
python3 scripts/check_touchpoints.py

# The build reads these; empty is fine for a compile.
touch local.properties local.dev.properties
if [ -z "${NUVIO_RELEASE_STORE_FILE:-}" ]; then
  key="${RUNNER_TEMP:-/tmp}/quick-check.jks"
  [ -f "$key" ] || keytool -genkeypair -keystore "$key" -storepass android -alias quick -keypass android \
    -dname "CN=Quick check" -keyalg RSA -keysize 2048 -validity 10000 >/dev/null 2>&1
  export NUVIO_RELEASE_STORE_FILE="$key" NUVIO_RELEASE_KEY_ALIAS=quick NUVIO_RELEASE_KEY_PASSWORD=android NUVIO_RELEASE_STORE_PASSWORD=android
fi
chmod +x gradlew
./gradlew :app:compileFullDebugKotlin --console=plain
