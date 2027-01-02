#!/usr/bin/env bash
# Usage: ANDROID_JAR=... tests/run-java-tests.sh
set -euo pipefail
# The oldest Android this app runs on lacks these, and the compiler here doesn't know.
if grep -rnE "Files\.(readString|writeString|mismatch)\(|\.toList\(\)" "$(dirname "$0")/../android/java"; then echo "FAIL not on Android 12"; exit 1; fi
cd "$(dirname "$0")/.."
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
python3 tests/homebrew/make_game.py "$W/games/card" >/dev/null
P=android/java/com/catonix/tekken7
javac -nowarn -d "$W/c" -cp "$ANDROID_JAR" $P/{ParamSfo,GameCheck,GameSource,PickedTree,DriverStore,StoragePath,DpadMath,RunReport,ReportUpload,Prefs,LogExport,GameSettings,NativeConverter,PadLayout,Pace}.java tests/java/com/catonix/tekken7/LauncherTests.java
java -cp "$W/c:$ANDROID_JAR" com.catonix.tekken7.LauncherTests "$W/games/card" "$PWD/tests/converter/ps4convert-static" "$PWD/android/assets/native_check.bin"
