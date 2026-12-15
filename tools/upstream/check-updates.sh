#!/usr/bin/env bash
# Reports whether newer upstream releases exist than pinned in versions.env.
# Exit code 0 always; prints a markdown summary (used by the nightly workflow to open an issue).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# shellcheck source=/dev/null
. "$ROOT/tools/upstream/versions.env"

latest() { gh api "repos/$1/releases?per_page=20" --jq "[.[] | select(.prerelease==$2)][0].tag_name // \"-\""; }

ng_any="$(gh api repos/2dust/v2rayNG/releases?per_page=1 --jq '.[0].tag_name')"
ng_stable="$(latest 2dust/v2rayNG false)"
lite="$(latest 2dust/AndroidLibXrayLite false)"
core="$(latest XTLS/Xray-core false)"

echo "| Component | Pinned | Latest | Update? |"
echo "|---|---|---|---|"
row() { if [ "$2" = "$3" ]; then u="no"; else u="**yes**"; fi; echo "| $1 | $2 | $3 | $u |"; }
row "v2rayNG (any)" "$V2RAYNG_TAG" "$ng_any"
echo "| v2rayNG (stable) | - | $ng_stable | info |"
row "AndroidLibXrayLite" "$XRAY_LITE_TAG" "$lite"
row "Xray-core" "$XRAY_CORE_TAG" "$core"
