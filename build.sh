#!/bin/bash
set -e
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/android-build/jdk-17.0.21.1+2}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="${BUILD_TOOLS:-${ANDROID_HOME:+$ANDROID_HOME/build-tools/34.0.0}}"
BT="${BT:-$HOME/workspace/tools/android-build/sdk/build-tools/34.0.0}"
ANDROID_JAR="${ANDROID_JAR:-${ANDROID_HOME:+$ANDROID_HOME/platforms/android-34/android.jar}}"
ANDROID_JAR="${ANDROID_JAR:-$HOME/workspace/tools/android-build/sdk/platforms/android-34/android.jar}"
if [ ! -x "$BT/aapt2" ] && [ -n "$ANDROID_HOME" ]; then BT="$ANDROID_HOME/build-tools/34.0.0"; fi
if [ ! -f "$ANDROID_JAR" ] && [ -n "$ANDROID_HOME" ]; then ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"; fi
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/gen build/classes build/dex

echo "[1/6] aapt2 compile"
"$BT/aapt2" compile --dir res -o build/res.zip

echo "[2/6] aapt2 link"
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java build/gen \
  --min-sdk-version 26 --target-sdk-version 34 \
  build/res.zip

echo "[3/6] javac"
find src build/gen -name "*.java" > build/sources.txt
javac -J-Xmx512m -encoding UTF-8 -source 8 -target 8 \
  -classpath "$ANDROID_JAR" -d build/classes @build/sources.txt

echo "[4/6] d8"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  $(find build/classes -name "*.class")

echo "[5/6] dex 넣고 zipalign"
cd build
# classes.dex는 루트에 있어야 함
mkdir -p dexroot && cp dex/classes.dex dexroot/classes.dex
cd dexroot && zip -q ../unsigned.apk classes.dex && cd ..
"$BT/zipalign" -f 4 unsigned.apk aligned.apk
cd ..

echo "[6/6] 서명"
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=KaiVoice Debug,O=KaiVoice,C=KR" > /dev/null 2>&1
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out kaivoice-android.apk build/aligned.apk

echo "BUILD OK"
ls -la kaivoice-android.apk
"$BT/aapt2" dump badging kaivoice-android.apk | head -8
