#!/usr/bin/env bash
set -euo pipefail

# Build and sideload AmpTV onto a Verizon Fios Google TV box over Wi-Fi/Ethernet.
# Usage: ./scripts/sideload.sh <FIOS_BOX_IP> [PORT]

if [[ $# -lt 1 ]]; then
  echo "Usage: $0 <FIOS_BOX_IP> [PORT (default 5555)]"
  exit 1
fi

BOX_IP="$1"
BOX_PORT="${2:-5555}"
APK_PATH="app/build/outputs/apk/debug/app-debug.apk"

echo "==> Building AmpTV debug APK..."
./gradlew :app:assembleDebug

echo "==> Connecting to Verizon Fios Google TV box at ${BOX_IP}:${BOX_PORT}..."
adb connect "${BOX_IP}:${BOX_PORT}"

echo "==> Installing APK..."
adb -s "${BOX_IP}:${BOX_PORT}" install -r "${APK_PATH}"

echo "==> Launching AmpTV..."
adb -s "${BOX_IP}:${BOX_PORT}" shell monkey -p com.amptv.plex -c android.intent.category.LEANBACK_LAUNCHER 1

echo "Done! AmpTV is now running on your Verizon Fios Google TV box."
