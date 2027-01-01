#!/bin/bash
# Builds the MT plugin v2 compatibility API and the compile-time class path YunKit uses to compile v2 (.java) plugins on the phone.
set -e
cd "$(dirname "$0")"
source /workspace/work/tools/env.sh
D8="$ANDROID_HOME/build-tools/35.0.0/d8"
L=/workspace/work/mtapi
A=../app/src/main/assets/mtp
rm -rf out && mkdir -p out/classes "$A"
javac -nowarn --release 8 -cp "$ANDROID_HOME/platforms/android-35/android.jar" -d out/classes $(find src -name '*.java')
(cd out/classes && jar cf ../v2api.jar .)
# runtime dex: v2 API + support annotations (okhttp/okio come from the app at run time)
"$D8" --min-api 26 --lib "$ANDROID_HOME/platforms/android-35/android.jar" --output out out/v2api.jar $L/support-annotations-27.1.1.jar
mv out/classes.dex "$A/v2api.dex"
# compile-time class path
cp out/v2api.jar "$A/v2api.jar"
cp $L/support-annotations-27.1.1.jar "$A/annotations.jar"
cp $L/okhttp-3.12.13.jar "$A/okhttp.jar"
cp $L/okio-1.17.2.jar "$A/okio.jar"
# boot class path: the public Java / Android API stubs plugins may touch
rm -rf out/boot && mkdir out/boot && (cd out/boot && unzip -q "$ANDROID_HOME/platforms/android-35/android.jar" 'java/*' 'javax/*' 'org/json/*' 'org/xml/*' 'org/w3c/*' \
  'android/content/*' 'android/os/*' 'android/text/*' 'android/util/*' 'android/graphics/*' 'android/view/*' 'android/widget/*' 'android/net/*' \
  'android/app/*' 'android/database/*' 'android/webkit/*' 'android/icu/*' 'android/content/res/*' 'android/R*' 2>/dev/null || true; zip -qr9 ../boot.jar .)
cp out/boot.jar "$A/boot.jar"
ls -la "$A"
