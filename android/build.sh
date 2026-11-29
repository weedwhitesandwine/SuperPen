#!/bin/bash
# Builds SuperPen.apk without Gradle: javac -> d8 -> aapt2 -> zipalign -> apksigner.
#
# Needs a JDK (17+) and the Android SDK with build-tools 35.0.0 and platform android-35.
#   ANDROID_HOME   SDK folder (default ~/Android/Sdk)
#   JAVA_HOME      JDK folder (default: the javac on PATH)
#   SUPERPEN_KEYSTORE / SUPERPEN_KS_PASS   your signing key; without them a throwaway key
#                  is made in build/ (fine for your own use).
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
BT=$SDK/build-tools/35.0.0
JAR=$SDK/platforms/android-35/android.jar
JAVAC=${JAVA_HOME:+$JAVA_HOME/bin/}javac
for f in "$BT/d8" "$BT/aapt2" "$JAR"; do [ -e "$f" ] || { echo "missing $f (install build-tools 35.0.0 and platform android-35)"; exit 1; }; done

rm -rf build/classes build/dex build/*.apk build/res.zip
mkdir -p build/classes build/dex
"$JAVAC" -nowarn -Xlint:-options --source 11 --target 11 -classpath "$JAR" -d build/classes $(find src -name '*.java')
"$BT/d8" --lib "$JAR" --min-api 28 --output build/dex $(find build/classes -name '*.class')
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -o build/base.apk build/res.zip
(cd build/dex && zip -q ../base.apk classes.dex)
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk

KS=${SUPERPEN_KEYSTORE:-build/throwaway.keystore}
PASS=${SUPERPEN_KS_PASS:-superpen}
if [ ! -e "$KS" ]; then
    keytool -genkeypair -keystore "$KS" -storepass "$PASS" -keypass "$PASS" -alias superpen \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SuperPen" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$PASS" --key-pass "pass:$PASS" --out build/SuperPen.apk build/aligned.apk 2>/dev/null
rm -f build/base.apk build/aligned.apk
echo "built android/build/SuperPen.apk"
