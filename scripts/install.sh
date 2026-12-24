#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
APK=app/build/outputs/apk/debug/app-debug.apk
[ -f "$APK" ] || { echo "Сначала: scripts/check.sh :app:assembleDebug"; exit 1; }
if adb devices 2>/dev/null | grep -qE '\sdevice$'; then
  adb install -r "$APK"
else
  cp "$APK" "$HOME/storage/downloads/pocketcode-debug.apk"
  termux-open "$HOME/storage/downloads/pocketcode-debug.apk"
  echo "Подтвердите установку на экране телефона"
fi
