#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
command -v java >/dev/null || { echo "Install Java 17 first"; exit 1; }
command -v gradle >/dev/null || { echo "Install compatible Gradle or use GitHub Actions"; exit 1; }
gradle --no-daemon assembleDebug
echo "APK: app/build/outputs/apk/debug/app-debug.apk"
