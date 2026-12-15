#!/usr/bin/env bash
# Build Shpun Easy: native deps (pinned) -> shpun-core unit tests -> app unit tests -> APK.
# Usage: tools/build-shpun.sh [debug|release]   (release needs signing env, see docs)
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=/dev/null
. "$ROOT/tools/env.sh"
# shellcheck source=/dev/null
. "$ROOT/tools/upstream/versions.env"
TYPE="${1:-debug}"
export NDK_HOME="$ANDROID_HOME/ndk/$NDK_VERSION"
A="$ROOT/android"

# 1) hev-socks5-tunnel at the pinned commit (same layout as upstream submodule)
if [ ! -f "$A/libs/arm64-v8a/libhev-socks5-tunnel.so" ] && [ ! -f "$A/hev-socks5-tunnel/Android.mk" ]; then
  rm -rf "$A/hev-socks5-tunnel"
  git clone -q https://github.com/heiher/hev-socks5-tunnel.git "$A/hev-socks5-tunnel"
  git -C "$A/hev-socks5-tunnel" -c advice.detachedHead=false checkout -q "$HEV_COMMIT"
  git -C "$A/hev-socks5-tunnel" submodule update --init --recursive -q
fi
if [ ! -f "$A/libs/arm64-v8a/libhev-socks5-tunnel.so" ]; then
  cd "$A"
  if [ -f "$NDK_HOME/ndk-build.cmd" ] && [ ! -f "$NDK_HOME/ndk-build" ]; then
    mkdir -p "$ROOT/.upstream"
    printf '#!/usr/bin/env bash\nexec "%s/ndk-build.cmd" "$@"\n' "$NDK_HOME" > "$ROOT/.upstream/ndk-build-shim"
    chmod +x "$ROOT/.upstream/ndk-build-shim"
    sed "s#\"\$NDK_HOME/ndk-build\"#\"$ROOT/.upstream/ndk-build-shim\"#g" compile-hevtun.sh > "$ROOT/.upstream/compile-hevtun-win.sh"
    cp "$ROOT/.upstream/compile-hevtun-win.sh" "$A/.compile-hevtun-win.sh"
    bash "$A/.compile-hevtun-win.sh"; rm -f "$A/.compile-hevtun-win.sh"
  else
    bash compile-hevtun.sh
  fi
fi
mkdir -p "$A/V2rayNG/app/libs"
cp -r "$A/libs/"* "$A/V2rayNG/app/libs/"

# 2) libv2ray.aar pinned by tag + sha256
AAR="$A/V2rayNG/app/libs/libv2ray.aar"
[ -f "$AAR" ] || curl -fsSL -o "$AAR" "https://github.com/2dust/AndroidLibXrayLite/releases/download/$XRAY_LITE_TAG/libv2ray.aar"
sum="$(sha256sum "$AAR" | awk '{print $1}')"
[ "$sum" = "$LIBV2RAY_AAR_SHA256" ] || { echo "libv2ray.aar sha256 mismatch: $sum"; exit 1; }

# 3) Gradle
cd "$A/V2rayNG"
echo "sdk.dir=$(cygpath -m "$ANDROID_HOME" 2>/dev/null || echo "$ANDROID_HOME")" > local.properties
V="$(tr '[:lower:]' '[:upper:]' <<< "${TYPE:0:1}")${TYPE:1}"
./gradlew --no-daemon -PNDK_VERSION="$NDK_VERSION" \
  :shpun-core:testDebugUnitTest \
  ":app:assembleShpun$V"
find app/build/outputs/apk/shpun -name '*.apk' -exec ls -la {} \;
