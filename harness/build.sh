#!/usr/bin/env bash
# WinLayer M1 harness: hand-rolled APK build (no Gradle) using the SDK in ../tools.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${WINLAYER_SDK:-$PWD/../tools/android-sdk}"
BT="$SDK/build-tools/android-15"
AJAR="$SDK/platforms/android-35/android.jar"
JDK="${JAVA_HOME:-$PWD/../../gamehub-ultralite/tools/jdk-17.0.21.1+2}"
export JAVA_HOME="$JDK"
export PATH="$JDK/bin:$BT:$PATH"

OUT=build
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex"

echo "[1/6] aapt2 link"
aapt2 link \
  -I "$AJAR" \
  --manifest AndroidManifest.xml \
  -A assets \
  --no-compress \
  --min-sdk-version 26 \
  --target-sdk-version 28 \
  -o "$OUT/base.apk"

echo "[2/6] javac"
find src -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -cp "$AJAR" -d "$OUT/classes" @"$OUT/sources.txt"

echo "[3/6] d8"
d8 --min-api 26 --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

echo "[4/6] pack dex"
cp "$OUT/base.apk" "$OUT/harness-unsigned.apk"
(cd "$OUT/dex" && zip -q "../harness-unsigned.apk" classes.dex)

echo "[5/6] zipalign"
zipalign -f -p 4 "$OUT/harness-unsigned.apk" "$OUT/harness-aligned.apk"

echo "[6/6] sign"
KS=debug.keystore
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass winlayer -keypass winlayer \
    -alias harness -keyalg RSA -keysize 2048 -validity 3650 \
    -dname "CN=WinLayer Harness, O=Noboru, C=JP" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-pass pass:winlayer --key-pass pass:winlayer \
  --out harness.apk "$OUT/harness-aligned.apk"

apksigner verify harness.apk
ls -la harness.apk
echo "BUILD_OK"
