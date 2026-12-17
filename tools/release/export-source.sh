#!/usr/bin/env bash
# Export the GPL-3.0 "Corresponding Source" of Shpun Easy for the public mirror (ADR-0003).
# Only committed files from an allowlist are exported; the export aborts on any secret-scan hit.
#
# Usage: tools/release/export-source.sh <git-ref> <out-dir>
#   e.g. tools/release/export-source.sh v0.1.0 /tmp/shpun-easy-src
set -euo pipefail
REF="${1:?usage: export-source.sh <git-ref> <out-dir>}"
OUT="${2:?usage: export-source.sh <git-ref> <out-dir>}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"

# What the APK is built from. Keep in sync with ADR-0003.
ALLOW=(android tools branding tests/contracts/activation tests/contracts/device docs/decisions)
# Files allowed to contain scan hits on purpose (published TEST key, fixtures): exact "<sha256>  <path>" lines.
# A changed file no longer matches its hash and is scanned again (#9).
# Read from the exported commit itself (not from the working tree), see below.
SCAN_ALLOWLIST_PATH="tools/release/scan-allowlist.sha256"
# Hits in files byte-identical to the pristine upstream import are already public upstream (test fixtures).
VENDOR_REF="${VENDOR_REF:-vendor/v2rayng}"

SHA="$(git rev-parse --verify "$REF^{commit}")"
git rev-parse -q --verify "$VENDOR_REF^{commit}" >/dev/null || { echo "missing $VENDOR_REF (fetch it)" >&2; exit 1; }
mkdir -p "$OUT"
if [ -n "$(ls -A "$OUT" 2>/dev/null | grep -v '^\.git$' || true)" ]; then
  # Replace previous export content but keep the mirror's .git
  find "$OUT" -mindepth 1 -maxdepth 1 ! -name .git -exec rm -rf {} +
fi

git -c core.autocrlf=false archive --format=tar "$SHA" -- "${ALLOW[@]}" | tar -x -C "$OUT"

# ---- secret scan (fail closed) ----
# Prints only paths and rule names, never matched content (CI logs are readable).
hits=0
SCAN_ALLOWLIST="$OUT/$SCAN_ALLOWLIST_PATH"
fail() { echo "SECRET-SCAN [$1]: $2"; hits=1; }

exempt() { # $1 = path relative to $OUT
  local f="$1" sum
  # Unchanged upstream file: already public upstream (e.g. upstream unit-test fixtures).
  if [ "$(git rev-parse -q --verify "$SHA:$f" 2>/dev/null)" = "$(git rev-parse -q --verify "$VENDOR_REF:$f" 2>/dev/null || echo none)" ]; then
    return 0
  fi
  sum="$(sha256sum "$OUT/$f" | awk '{print $1}')"
  [ -f "$SCAN_ALLOWLIST" ] && grep -qxF "$sum  $f" "$SCAN_ALLOWLIST"
}

scan() { # $1 = rule name, $2 = extended regex; text and binary files alike
  local files rc=0 errf
  errf="$(mktemp)"
  files="$(cd "$OUT" && grep -rlaE -e "$2" -- . 2>"$errf")" || rc=$?
  if [ "$rc" -gt 1 ]; then fail "$1" "grep failed (rc=$rc): $(head -c 300 "$errf")"; rm -f "$errf"; return; fi
  rm -f "$errf"
  while IFS= read -r f; do
    [ -z "$f" ] && continue
    f="${f#./}"
    exempt "$f" || fail "$1" "$f"
  done <<< "$files"
}
scan "private key block"   '-----BEGIN ([A-Z]+ )?PRIVATE KEY-----'
scan "github token"        '(ghp|gho|ghs|ghu|github_pat)_[A-Za-z0-9_]{20,}'
scan "telegram bot token"  '[0-9]{8,10}:AA[A-Za-z0-9_-]{30,}'
scan "aws key"             'AKIA[0-9A-Z]{16}'
scan "password assignment" '(password|passwd|secret|api[_-]?key|token)[[:space:]]*[:=][[:space:]]*["'"'"'][^"'"'"'$\{ ]{8,}["'"'"']'
scan "real vless uuid"     'vless://[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}@'
scan "shpun subscription"  'https?://[^ "]*(shpyn|shpun|sdnonline)[^ "]*/(sub|s|api)/[A-Za-z0-9_-]{8,}'

# Forbidden file names.
while IFS= read -r f; do
  [ -n "$f" ] && fail "forbidden file" "${f#./}"
done <<< "$(cd "$OUT" && find . -type f \( -name '*.jks' -o -name '*.keystore' -o -name '*.p12' -o -name '*.pfx' -o -name '*.pem' -o -name '*.key' -o -name '.env' -o -name 'local.properties' -o -name '*.real.json' -o -name '*.prod.json' \))"

# Binary files: only known asset types; keystores are caught by magic bytes whatever their name.
while IFS= read -r f; do
  [ -z "$f" ] && continue
  f="${f#./}"
  [ -s "$OUT/$f" ] || continue
  grep -qI . "$OUT/$f" && continue  # text
  magic="$(head -c 4 "$OUT/$f" | od -An -tx1 | tr -d ' \n')"
  case "$magic" in feedfeed|cececece) fail "keystore (magic)" "$f"; continue ;; esac
  case "$f" in
    *.png|*.webp|*.jpg|*.ttf|*.otf) ;;
    */gradle/wrapper/gradle-wrapper.jar) ;;
    *) exempt "$f" || fail "unexpected binary" "$f" ;;
  esac
done <<< "$(cd "$OUT" && find . -type f)"

if [ "$hits" -ne 0 ]; then
  echo "Export ABORTED: review the paths above. Nothing must be published." >&2
  exit 2
fi

# ---- license and provenance ----
cp "$OUT/android/LICENSE" "$OUT/LICENSE"
# shellcheck source=/dev/null
. "$OUT/tools/upstream/versions.env"
cat > "$OUT/NOTICE.md" <<'EOF'
# NOTICE

Shpun Easy is a modified version of [v2rayNG](https://github.com/2dust/v2rayNG) and is distributed under the
GNU General Public License v3.0 (see `LICENSE`).

Third-party components:
- v2rayNG — GPL-3.0 — https://github.com/2dust/v2rayNG
- AndroidLibXrayLite (libv2ray.aar) — LGPL-3.0 — https://github.com/2dust/AndroidLibXrayLite
- Xray-core — MPL-2.0 — https://github.com/XTLS/Xray-core
- hev-socks5-tunnel — MIT — https://github.com/heiher/hev-socks5-tunnel
- Bouncy Castle — MIT-style — https://www.bouncycastle.org/licence.html
- Other Gradle dependencies — see the in-app "About / licenses" screen.

The names "Shpun" and "Shpun Easy" and the Shpun logo are trademarks of their owner and are NOT licensed
under the GPL. Redistributed or modified versions must remove the Shpun branding
(`android/V2rayNG/app/src/shpun/res`, `branding/`).
EOF
cat > "$OUT/SOURCE.md" <<EOF
# Shpun Easy — source code

Corresponding source of the Shpun Easy Android application.

| | |
|---|---|
| Release ref | \`$REF\` |
| Commit | \`$SHA\` |
| v2rayNG base | \`$V2RAYNG_TAG\` |
| AndroidLibXrayLite | \`$XRAY_LITE_TAG\` (libv2ray.aar sha256 \`$LIBV2RAY_AAR_SHA256\`) |
| Xray-core | \`$XRAY_CORE_TAG\` |
| hev-socks5-tunnel | \`$HEV_COMMIT\` |
| NDK | \`$NDK_VERSION\` |

## Build
Requirements: JDK 21, Android SDK (platform android-37.1, build-tools 37.0.0), NDK $NDK_VERSION, bash, git, curl.

    bash tools/build-shpun.sh release   # or: debug

The script fetches hev-socks5-tunnel at the pinned commit, builds it with the NDK, downloads
libv2ray.aar for the pinned tag, verifies its SHA-256, runs unit tests and assembles the APK.
Release signing keys are not part of the source; sign with your own key.

Upstream changes are listed in \`android/UPSTREAM.md\`.
EOF
cp "$OUT/SOURCE.md" "$OUT/README.md"
echo "Exported $REF ($SHA) to $OUT — secret scan clean."
