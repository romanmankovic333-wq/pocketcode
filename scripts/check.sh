#!/data/data/com.termux/files/usr/bin/bash
set -o pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-$PREFIX/lib/jvm/java-21-openjdk}"
if grep -rnE 'TODO\(|// *TODO|FIXME|NotImplementedError' core/src app/src --include='*.kt' 2>/dev/null; then
  echo "CHECK FAILED: найдены заглушки"
  exit 1
fi
if ./gradlew --console=plain -q "$@" 2>&1 | tail -n 80; then
  echo "CHECK OK: $*"
else
  echo "CHECK FAILED: $*"
  exit 1
fi
