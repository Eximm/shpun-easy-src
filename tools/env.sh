# shellcheck shell=bash
# Build environment for Shpun Easy. Source it:  . tools/env.sh
# Defaults match the owner's Windows machine (Git Bash); CI overrides via env.
: "${DEVTOOLS:=/e/DevTools}"
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_HOME="$(ls -d "$DEVTOOLS"/jdk-21* 2>/dev/null | head -1)"
fi
: "${ANDROID_HOME:=$DEVTOOLS/android-sdk}"
: "${GRADLE_USER_HOME:=$DEVTOOLS/gradle-home}"
export JAVA_HOME ANDROID_HOME GRADLE_USER_HOME
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$PATH"
# Windows: JDK creates AF_UNIX sockets (Selector wakeup) in %TEMP%; a non-ASCII profile path
# breaks it with "Unable to establish loopback connection". Keep temp on an ASCII path.
if [ -d "$DEVTOOLS" ]; then
  mkdir -p "$DEVTOOLS/tmp"
  _t="$(cygpath -w "$DEVTOOLS/tmp" 2>/dev/null || echo "$DEVTOOLS/tmp")"
  export TMP="$_t" TEMP="$_t" TMPDIR="$DEVTOOLS/tmp"
  export JAVA_TOOL_OPTIONS="-Djdk.net.unixdomain.tmpdir=$_t -Djava.io.tmpdir=$_t"
  # Emulator/AVD data and debug.keystore outside the non-ASCII profile path
  export ANDROID_USER_HOME="${ANDROID_USER_HOME:-$DEVTOOLS/android-user}"
  export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$ANDROID_USER_HOME/avd}"
fi
