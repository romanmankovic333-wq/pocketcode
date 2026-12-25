#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
APK=app/build/outputs/apk/debug/app-debug.apk
[ -f "$APK" ] || { echo "Сначала: scripts/check.sh :app:assembleDebug"; exit 1; }
if adb devices 2>/dev/null | grep -qE '\sdevice$'; then
  adb install -r "$APK"
else
  VERSION="$(sed -n 's/^[[:space:]]*versionName = "\(.*\)"/\1/p' app/build.gradle.kts | head -n 1)"
  TARGET="$HOME/storage/downloads/pocketcode-${VERSION:-debug}.apk"
  cp "$APK" "$TARGET"
  echo "APK скопирован: $TARGET"
  termux-open "$TARGET"
  echo "Подтвердите установку на экране телефона"
fi
