#!/usr/bin/env bash
set -euo pipefail

TV="${1:-192.168.2.100:41851}"
ADB="/tmp/platform-tools/adb"

rm -rf /tmp/pleksamp-apk
mkdir -p /tmp/pleksamp-apk

LATEST_ZIP=$(ls -t ~/Downloads/PleksAmp-apk*.zip ~/Downloads/AmpTV-google-tv-apk*.zip 2>/dev/null | head -n 1 || true)
LATEST_APK=$(find ~/Downloads -maxdepth 3 -name "app-debug*.apk" -print0 2>/dev/null | xargs -0 ls -t 2>/dev/null | head -n 1 || true)

NEW_APK=""
if [ -n "$LATEST_ZIP" ] && { [ -z "$LATEST_APK" ] || [ "$LATEST_ZIP" -nt "$LATEST_APK" ]; }; then
  echo "Unzipping newest archive: $LATEST_ZIP"
  unzip -o -q "$LATEST_ZIP" -d /tmp/pleksamp-apk
  NEW_APK=$(find /tmp/pleksamp-apk -name "*.apk" | head -n 1)
elif [ -n "$LATEST_APK" ]; then
  NEW_APK="$LATEST_APK"
fi

if [ -z "$NEW_APK" ] || [ ! -f "$NEW_APK" ]; then
  echo "ERROR: No PleksAmp APK or zip found in ~/Downloads."
  echo "Newest files in ~/Downloads:"
  ls -lt ~/Downloads | head -n 8
  exit 1
fi

echo "Installing: $NEW_APK"
ls -lh "$NEW_APK"
"$ADB" connect "$TV" >/dev/null || true

if ! "$ADB" -s "$TV" install -r "$NEW_APK"; then
  echo "Signature mismatch — uninstalling old build and reinstalling..."
  "$ADB" -s "$TV" uninstall com.amptv.plex || true
  "$ADB" -s "$TV" install "$NEW_APK"
fi

"$ADB" -s "$TV" shell dumpsys package com.amptv.plex | grep -E "versionName|versionCode"
"$ADB" -s "$TV" shell monkey -p com.amptv.plex -c android.intent.category.LEANBACK_LAUNCHER 1 >/dev/null
echo "Done — PleksAmp launched on $TV"
