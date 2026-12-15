#!/usr/bin/env bash
# Reproducible build of the *unmodified* upstream v2rayNG at the pinned tag.
# Purpose: reference build to prove the toolchain and to diff behaviour against Shpun Easy.
# Usage: tools/upstream/build-v2rayng.sh [workdir]   (default: .upstream/v2rayNG-<tag>)
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# shellcheck source=/dev/null
. "$ROOT/tools/env.sh"
# shellcheck source=/dev/null
. "$ROOT/tools/upstream/versions.env"

WORK="${1:-$ROOT/.upstream/v2rayNG-$V2RAYNG_TAG}"
export NDK_HOME="$ANDROID_HOME/ndk/$NDK_VERSION"

if [ ! -d "$WORK/.git" ]; then
  git -c core.autocrlf=false clone --branch "$V2RAYNG_TAG" --depth 1 https://github.com/2dust/v2rayNG.git "$WORK"
fi
cd "$WORK"
git -c advice.detachedHead=false checkout -q "$V2RAYNG_TAG"
git submodule update --init --depth 50 hev-socks5-tunnel
( cd hev-socks5-tunnel && git submodule update --init --recursive --depth 50 )

# Verify submodule pins match versions.env
actual_lite="$(git ls-tree HEAD AndroidLibXrayLite | awk '{print $3}')"
actual_hev="$(git ls-tree HEAD hev-socks5-tunnel | awk '{print $3}')"
[ "$actual_lite" = "$XRAY_LITE_COMMIT" ] || { echo "AndroidLibXrayLite pin mismatch: $actual_lite"; exit 1; }
[ "$actual_hev" = "$HEV_COMMIT" ] || { echo "hev-socks5-tunnel pin mismatch: $actual_hev"; exit 1; }

# 1) libhevtun via NDK (Windows: ndk-build.cmd; upstream script expects $NDK_HOME/ndk-build)
if [ ! -f libs/arm64-v8a/libhev-socks5-tunnel.so ]; then
  if [ -f "$NDK_HOME/ndk-build.cmd" ] && [ ! -f "$NDK_HOME/ndk-build" ]; then
    printf '#!/usr/bin/env bash\nexec "%s/ndk-build.cmd" "$@"\n' "$NDK_HOME" > "$WORK/.ndk-build-shim"
    chmod +x "$WORK/.ndk-build-shim"
    sed "s#\"\$NDK_HOME/ndk-build\"#\"$WORK/.ndk-build-shim\"#g" compile-hevtun.sh > .compile-hevtun-win.sh
    bash .compile-hevtun-win.sh
  else
    bash compile-hevtun.sh
  fi
fi
mkdir -p V2rayNG/app/libs
cp -r libs/* V2rayNG/app/libs/

# 2) libv2ray.aar from the AndroidLibXrayLite release matching the submodule tag
AAR=V2rayNG/app/libs/libv2ray.aar
if [ ! -f "$AAR" ]; then
  curl -fsSL -o "$AAR" "https://github.com/2dust/AndroidLibXrayLite/releases/download/$XRAY_LITE_TAG/libv2ray.aar"
fi
sum="$(sha256sum "$AAR" | awk '{print $1}')"
echo "libv2ray.aar sha256=$sum"
if [ -n "${LIBV2RAY_AAR_SHA256:-}" ] && [ "$sum" != "$LIBV2RAY_AAR_SHA256" ]; then
  echo "libv2ray.aar checksum mismatch (expected $LIBV2RAY_AAR_SHA256)"; exit 1
fi

# 3) Gradle (debug, unsigned-by-us; universal + per-ABI)
cd V2rayNG
echo "sdk.dir=$(cygpath -m "$ANDROID_HOME" 2>/dev/null || echo "$ANDROID_HOME")" > local.properties
./gradlew --no-daemon assemblePlaystoreDebug -PNDK_VERSION="$NDK_VERSION"
find app/build/outputs/apk -name '*.apk' -exec ls -la {} \;
