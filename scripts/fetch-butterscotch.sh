#!/usr/bin/env bash
# Prepare third_party/butterscotch: upstream Butterscotch at the pinned commit plus our patch series.
# Usage: scripts/fetch-butterscotch.sh [remote-or-local-path]   (default: upstream GitHub URL)
# Idempotent: if the checkout already holds the pinned commit plus every patch, it does nothing.
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
REMOTE="${1:-${BUTTERSCOTCH_REMOTE:-https://github.com/ButterscotchRunner/Butterscotch}}"
PIN=9aa62ca
DEST="$HERE/third_party/butterscotch"
PATCHES=("$HERE"/patches/butterscotch/*.patch)
if [ -d "$DEST/.git" ] && [ "$(git -C "$DEST" rev-list --count $PIN..HEAD)" = "${#PATCHES[@]}" ]; then
  echo "third_party/butterscotch already at $PIN + ${#PATCHES[@]} patches"; exit 0
fi
rm -rf "$DEST"; mkdir -p "$HERE/third_party"
git clone --quiet "$REMOTE" "$DEST"
git -C "$DEST" checkout --quiet -b twinport $PIN
export GIT_COMMITTER_NAME=twinport GIT_COMMITTER_EMAIL=noreply@users.noreply.github.com
git -C "$DEST" -c commit.gpgsign=false am --quiet "${PATCHES[@]}"
echo "third_party/butterscotch: $PIN + ${#PATCHES[@]} patches applied"
