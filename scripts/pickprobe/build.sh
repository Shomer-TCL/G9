#!/bin/bash
# Builds the check's helper app into $1, signed with a throwaway key made here.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
out=$1
sdk=${ANDROID_HOME:-$ANDROID_SDK_ROOT}
tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
jar=$sdk/platforms/android-36/android.jar
work=$(mktemp -d)
mkdir -p "$work/classes" "$(dirname "$out")"
javac -nowarn -source 11 -target 11 -classpath "$jar" -d "$work/classes" "$here"/src/dev/shomer/probe/Probe.java
"$tools/d8" --min-api 29 --lib "$jar" --output "$work" $(find "$work/classes" -name '*.class')
"$tools/aapt2" link -o "$work/raw.apk" -I "$jar" --manifest "$here/AndroidManifest.xml"
(cd "$work" && zip -q raw.apk classes.dex)
"$tools/zipalign" -f 4 "$work/raw.apk" "$work/aligned.apk"
keytool -genkeypair -keystore "$work/probe.p12" -storetype PKCS12 -storepass android -alias probe -keyalg RSA \
  -keysize 2048 -validity 30 -dname CN=probe 2>/dev/null
"$tools/apksigner" sign --ks "$work/probe.p12" --ks-pass pass:android --out "$out" "$work/aligned.apk"
