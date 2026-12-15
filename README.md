# Shpun Easy — source code

Corresponding source of the Shpun Easy Android application.

| | |
|---|---|
| Release ref | `d48390f` |
| Commit | `d48390f8d5598ec0179d05ee0b744a9dc105c043` |
| v2rayNG base | `2.4.6` |
| AndroidLibXrayLite | `v26.12.11` (libv2ray.aar sha256 `228e169a49c44a7f49474c8eff900201c035f2e1abe16088dfeeaee491544d20`) |
| Xray-core | `v26.11.9` |
| hev-socks5-tunnel | `75dbc1e9ace6c70d3d1b94df7c283efe1de7effc` |
| NDK | `30.0.16248370` |

## Build
Requirements: JDK 21, Android SDK (platform android-37.1, build-tools 37.0.0), NDK 30.0.16248370, bash, git, curl.

    bash tools/build-shpun.sh release   # or: debug

The script fetches hev-socks5-tunnel at the pinned commit, builds it with the NDK, downloads
libv2ray.aar for the pinned tag, verifies its SHA-256, runs unit tests and assembles the APK.
Release signing keys are not part of the source; sign with your own key.

Upstream changes are listed in `android/UPSTREAM.md`.
