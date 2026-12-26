#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
APK=app/build/outputs/apk/dev/app-dev.apk
[ -f "$APK" ] || { echo "Сначала: bash scripts/check.sh :app:assembleDev"; exit 1; }
VERSION="$(sed -n 's/^[[:space:]]*versionName = "\(.*\)"/\1/p' app/build.gradle.kts | head -n 1)"
TARGET="$HOME/storage/downloads/pocketcode-${VERSION:-dev}-dev.apk"
cp "$APK" "$TARGET"
echo "Dev APK скопирован: $TARGET"
termux-open "$TARGET"
echo "Подтвердите установку .dev-приложения на экране телефона"
