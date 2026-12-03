#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
sdk="${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK}"
tools="$sdk/build-tools/${ANDROID_BUILD_TOOLS:-36.0.0}"
platform="$sdk/platforms/android-35/android.jar"
jdk="${JAVA_HOME:?Set JAVA_HOME to Java 17 or newer}/bin"
mkdir -p build/{classes,dex}
"$jdk/javac" --release 17 -classpath "$platform" -d build/classes $(find src -name '*.java')
"$jdk/jar" cf build/classes.jar -C build/classes .
"$tools/d8" --min-api 26 --lib "$platform" --output build/dex build/classes.jar
"$tools/aapt2" link -o build/base.apk -I "$platform" --manifest AndroidManifest.xml
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$tools/zipalign" -f 4 build/unsigned.apk build/aligned.apk
# This disposable keystore signs a local demonstration build only.
if [[ ! -f build/demo-signing.p12 ]]; then
  "$jdk/keytool" -genkeypair -storetype PKCS12 -keystore build/demo-signing.p12 -storepass android \
    -keypass android -alias stocksprint-demo -dname 'CN=StockSprint Demo' -keyalg RSA -keysize 2048 -validity 3650
fi
"$tools/apksigner" sign --ks build/demo-signing.p12 --ks-pass pass:android --out build/stocksprint.apk build/aligned.apk
"$tools/apksigner" verify build/stocksprint.apk
printf 'Built %s\n' "$PWD/build/stocksprint.apk"
