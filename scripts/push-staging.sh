#!/usr/bin/env bash
# Push one file into the app's staging folder on the device in 16 MB chunks, verifying every chunk and the result (md5).
# Usage: push-staging.sh <adb-serial> <local-file> <device-staging-dir>
# The device-side destination is written as the shell user; chunks go through /data/local/tmp and are removed on exit.
set -euo pipefail
S="$1"; F="$2"; D="$3"; N=$(basename "$F"); T=/data/local/tmp/vschunks; W=$(mktemp -d)
trap 'rm -rf "$W"; adb -s "$S" shell "rm -rf $T" || true' EXIT
split -b 16m -a 3 "$F" "$W/c_"
adb -s "$S" shell "mkdir -p $T $D; rm -f $D/$N"
for c in "$W"/c_*; do
  b=$(basename "$c"); want=$(md5 -q "$c")
  for try in 1 2 3; do
    adb -s "$S" get-state >/dev/null
    adb -s "$S" push "$c" "$T/$b" >/dev/null || true
    got=$(adb -s "$S" shell "md5sum $T/$b" 2>/dev/null | cut -d' ' -f1 || true)
    [ "$want" = "$got" ] && break
    echo "chunk $b retry $try"; [ $try = 3 ] && { echo "chunk $b failed" >&2; exit 1; }
  done
  adb -s "$S" shell "cat $T/$b >> $D/$N; rm $T/$b"
done
want=$(md5 -q "$F"); got=$(adb -s "$S" shell "md5sum $D/$N" | cut -d' ' -f1)
echo "$N want=$want got=$got"; [ "$want" = "$got" ]
