#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="$HOME/android-sdk"
TOOLS="$SDK/termux-tools"
AAPT_SHA=f6a4783f86e4edb164df6e5444681f817039f5a75f626299e55904e82795e234

pkg install -y openjdk-21 unzip gh
export JAVA_HOME="$PREFIX/lib/jvm/java-21-openjdk"
export ANDROID_HOME="$SDK"
mkdir -p "$SDK/cmdline-tools" "$TOOLS" "$HOME/.gradle"

if [ ! -f "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  ZIP=$(ls -t "$HOME"/storage/downloads/commandlinetools-linux-*.zip 2>/dev/null | head -n1 || true)
  if [ -z "$ZIP" ]; then
    echo "Нет архива commandlinetools-linux-*_latest.zip в папке Загрузки (см. раздел 4.1 PLAN.md)"
    exit 1
  fi
  rm -rf "$SDK/cmdline-tools/tmp"
  unzip -q "$ZIP" -d "$SDK/cmdline-tools/tmp"
  mv "$SDK/cmdline-tools/tmp/cmdline-tools" "$SDK/cmdline-tools/latest"
  rmdir "$SDK/cmdline-tools/tmp"
fi

SM="$SDK/cmdline-tools/latest/bin/sdkmanager"
(yes || true) | sh "$SM" --sdk_root="$SDK" --licenses >/dev/null
if ! sh "$SM" --sdk_root="$SDK" "platforms;android-37.2" "build-tools;36.0.0"; then
  echo "Доступные платформы API 37:"
  sh "$SM" --sdk_root="$SDK" --list | grep "platforms;android-37" || true
  exit 1
fi

if [ ! -x "$TOOLS/aapt2" ]; then
  TMPZ="$TOOLS/tools.zip"
  gh release download 37.0.0 -R lzhiyong/android-sdk-tools \
    -p android-sdk-tools-static-aarch64.zip -O "$TMPZ" --clobber
  echo "$AAPT_SHA  $TMPZ" | sha256sum -c -
  unzip -oqj "$TMPZ" build-tools/aapt2 -d "$TOOLS"
  chmod +x "$TOOLS/aapt2"
  rm "$TMPZ"
fi
"$TOOLS/aapt2" version

touch "$HOME/.gradle/gradle.properties"
grep -q '^android.aapt2FromMavenOverride=' "$HOME/.gradle/gradle.properties" ||
  echo "android.aapt2FromMavenOverride=$TOOLS/aapt2" >> "$HOME/.gradle/gradle.properties"
echo "sdk.dir=$SDK" > local.properties
grep -q 'ANDROID_HOME=' "$HOME/.bashrc" 2>/dev/null || {
  echo "export JAVA_HOME=$JAVA_HOME"
  echo "export ANDROID_HOME=$SDK"
} >> "$HOME/.bashrc"
echo "SETUP OK"
