#!/usr/bin/env bash
# APK size guard (see "APK size" in LAUNCHER_RULES.md). Usage: scripts/check-apk-size.sh <apk>...
# Fails if a library we deliberately leave out is back in an APK (usually after a Nuvio One merge);
# warns if the all-in-one APK grows past WARN_MB.
set -euo pipefail
WARN_MB=${WARN_MB:-150}
status=0
for apk in "$@"; do
  libs=$(unzip -Z1 "$apk" | grep '^lib/' || true)
  bad=$(grep -E '^lib/x86(_64)?/|/libvlc(jni)?\.so$|/libonnxruntime\.so$|/libsherpa-onnx-jni\.so$' <<<"$libs" || true)
  # The Usenet engine stays out until the app has code that starts it (app/launcher.gradle).
  if [ ! -d app/src/main/java/com/nuvio/tv/core/usenet ]; then
    bad+=$(grep -E '/libnuvio_usenet\.so$' <<<"$libs" || true)
  fi
  if [ -n "$bad" ]; then
    echo "::error::$(basename "$apk") contains libraries we leave out (x86, VLC or the bundled speech engine):"
    echo "$bad"
    status=1
  fi
  mb=$(( $(stat -c %s "$apk") / 1048576 ))
  echo "$(basename "$apk"): ${mb} MB"
  if [ "$mb" -gt "$WARN_MB" ]; then
    echo "::warning::$(basename "$apk") is ${mb} MB (over ${WARN_MB} MB): check the size breakdown for what grew."
  fi
done
exit $status
