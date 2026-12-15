#!/usr/bin/env bash
# Import a new upstream v2rayNG tag into the vendor branch (see android/UPSTREAM.md).
# Usage: tools/upstream/update-v2rayng.sh <tag>
# Result: new commit on vendor/v2rayng; merge it into a feature branch and open a PR.
set -euo pipefail
TAG="${1:?usage: update-v2rayng.sh <tag>}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"

SRC="$ROOT/.upstream/v2rayNG-$TAG"
[ -d "$SRC/.git" ] || git clone --depth 1 --branch "$TAG" https://github.com/2dust/v2rayNG.git "$SRC"
COMMIT="$(git -C "$SRC" rev-parse --short HEAD)"
LITE="$(git -C "$SRC" ls-tree HEAD AndroidLibXrayLite | awk '{print $3}')"
HEV="$(git -C "$SRC" ls-tree HEAD hev-socks5-tunnel | awk '{print $3}')"

# Import in a clean temporary worktree: no untracked build output, upstream's nested .gitignore
# must not drop tracked files (gradle-wrapper.jar), and no CRLF conversion (Git for Windows).
WT="$ROOT/.upstream/vendor-wt"
rm -rf "$WT"; git worktree prune
git worktree add -q "$WT" vendor/v2rayng
git -C "$WT" rm -r -q android
mkdir -p "$WT/android"
git -C "$SRC" -c core.autocrlf=false archive --format=tar "$TAG" | tar -x -C "$WT/android"
git -C "$WT" -c core.autocrlf=false add -A -f android
# tar on Windows drops executable bits: restore them from upstream modes
git -C "$SRC" ls-tree -r "$TAG" | awk '$1=="100755"{print $4}' | while read -r f; do git -C "$WT" update-index --chmod=+x "android/$f"; done
git -C "$WT" commit -q -m "vendor: import upstream v2rayNG $TAG ($COMMIT) unmodified

AndroidLibXrayLite gitlink: $LITE
hev-socks5-tunnel gitlink: $HEV"
diff <(git -C "$SRC" ls-tree -r "$TAG" | grep -v ' commit ' | awk '{print $1, $3, $4}') \
     <(git ls-tree -r vendor/v2rayng -- android | awk '{print $1, $3, substr($4,9)}') \
  && echo "vendor == upstream $TAG (byte-identical)" || { echo "VENDOR MISMATCH"; exit 1; }
git worktree remove "$WT"
echo "Imported $TAG. Next: git switch -c claude/upstream-$TAG && git merge vendor/v2rayng"
echo "Then update tools/upstream/versions.env (AndroidLibXrayLite=$LITE, hev=$HEV) and android/UPSTREAM.md."
