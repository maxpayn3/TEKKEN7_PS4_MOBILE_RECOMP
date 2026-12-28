#!/usr/bin/env bash
# Packs the launcher and the native core into one signed test APK. No Gradle: only the Android SDK
# build tools and a JDK, so the same script runs on a CI machine and on a developer's own.
#
# Usage: build-apk.sh <native-lib-dir> <sdl3-source-dir> <out.apk> <version-code> <version-name>
# Env:   ANDROID_JAR, BUILD_TOOLS, KEYSTORE (test signing key, see android/signing/README.md)
set -euo pipefail
LIBS=$(realpath "$1"); SDL=$(realpath "$2"); OUT=$(realpath -m "$3"); CODE=$4; NAME=$5
HERE=$(cd "$(dirname "$0")" && pwd)
: "${ANDROID_JAR:?}" "${BUILD_TOOLS:?}"
KEYSTORE=${KEYSTORE:-$HERE/signing/catonix-test.jks}
mkdir -p "$(dirname "$OUT")"
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT

for lib in main SDL3 adrenotools hook_impl main_hook file_redirect_hook gsl_alloc_hook; do
    [ -f "$LIBS/lib$lib.so" ] || { echo "missing lib$lib.so in $LIBS" >&2; exit 1; }
done

mkdir -p "$W/apk/lib/arm64-v8a" "$W/classes" "$W/dex" "$W/assets"
cp "$HERE"/assets/* "$W/assets/"
"$BUILD_TOOLS/aapt2" compile --dir "$HERE/res" -o "$W/res.zip"
"$BUILD_TOOLS/aapt2" link -o "$W/base.apk" -I "$ANDROID_JAR" --manifest "$HERE/AndroidManifest.xml" \
    -A "$W/assets" --version-code "$CODE" --version-name "$NAME" "$W/res.zip"

find "$HERE/java" "$SDL/android-project/app/src/main/java" -name '*.java' > "$W/sources"
javac -nowarn -encoding UTF-8 --release 17 -Xlint:-options -cp "$ANDROID_JAR" -d "$W/classes" @"$W/sources"
find "$W/classes" -name '*.class' > "$W/classlist"
"$BUILD_TOOLS/d8" --release --min-api 31 --lib "$ANDROID_JAR" --output "$W/dex" @"$W/classlist"

cp "$LIBS"/lib{main,SDL3,adrenotools,hook_impl,main_hook,file_redirect_hook,gsl_alloc_hook}.so "$W/apk/lib/arm64-v8a/"
# ps4recomp is a program of its own that the launcher starts. See port/prebuilt/README.md.
cp "$HERE/../port/prebuilt/arm64-v8a/libps4convert.so" "$W/apk/lib/arm64-v8a/"
cp "$W/dex/classes.dex" "$W/apk/"
(cd "$W/apk" && zip -q -r "$W/base.apk" classes.dex lib)
"$BUILD_TOOLS/zipalign" -f -P 16 4 "$W/base.apk" "$W/aligned.apk"
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:catonix-test --ks-key-alias test \
    --min-sdk-version 31 --out "$OUT" "$W/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --min-sdk-version 31 "$OUT"
ls -l "$OUT"
