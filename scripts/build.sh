#!/usr/bin/env bash
# Build wrapper: the repo lives on a path with spaces, which breaks CMake and the NDK scripts, so build through a symlink.
# Usage: scripts/build.sh [gradle args]   (default: test assembleDebug)
# Needs: scripts/fetch-butterscotch.sh run once; JDK 17 and the Android SDK (platform 36, build-tools 36.0.0, cmake 3.22.1, NDK 27.2.12479018).
# Set TWINPORT_TOOLCHAINS to a directory holding jdk17/ and android-sdk-v1/ (default: ../recomp-building/toolchains).
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
TC="${TWINPORT_TOOLCHAINS:-$HERE/../recomp-building/toolchains}"
LINK="${TMPDIR:-/tmp}/twinport-vs-link"; TCLINK="${TMPDIR:-/tmp}/twinport-vs-toolchains"
ln -sfn "$HERE" "$LINK"; ln -sfn "$(cd "$TC" && pwd)" "$TCLINK"
export JAVA_HOME="${JAVA_HOME:-$TCLINK/jdk17/Contents/Home}"
export ANDROID_HOME="$TCLINK/android-sdk-v1"
"$HERE/scripts/fetch-butterscotch.sh" >/dev/null
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > "$HERE/local.properties"
cd "$LINK"
if [ $# -eq 0 ]; then set -- test assembleDebug; fi
exec ./gradlew --no-daemon "$@"
