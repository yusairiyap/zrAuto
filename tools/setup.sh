#!/bin/bash
# Installs the Android SDK this project compiles with, for a cloud session (needs dl.google.com allowed in
# the environment's network settings). Safe to run again: it skips what is there. No emulator: these machines have no /dev/kvm.
set -euo pipefail
export ANDROID_HOME=${ANDROID_HOME:-/opt/android}
TOOLS=commandlinetools-linux-17093898_latest.zip
MANAGER=$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager
if [ ! -x "$MANAGER" ]; then
    tmp=$(mktemp -d)
    trap 'rm -rf "$tmp"' EXIT
    curl -fsSL --retry 3 -o "$tmp/tools.zip" "https://dl.google.com/android/repository/$TOOLS"
    unzip -q "$tmp/tools.zip" -d "$tmp"
    mkdir -p "$ANDROID_HOME/cmdline-tools"
    mv "$tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
fi
# `yes` is cut off when the manager is done, which pipefail would call a failure.
(yes || true) | "$MANAGER" --licenses > /dev/null 2>&1
[ -d "$ANDROID_HOME/platforms/android-36" ] && [ -d "$ANDROID_HOME/build-tools/36.0.0" ] ||
    "$MANAGER" "platforms;android-36" "build-tools;36.0.0" > /dev/null 2>&1
echo "Android SDK ready in $ANDROID_HOME"
