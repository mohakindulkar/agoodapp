#!/usr/bin/env bash
# Builds GameTuner.apk without Gradle/Android SDK.
# Needs: javac (JDK 8+ runnable), JDK 8 java (for retrolambda), aapt, dalvik-exchange (dx), zipalign, apksigner.
# DEPS dir must contain android.jar (API 33), shizuku-rl.jar (Shizuku api+provider+aidl+shared, retrolambda'd).
set -euo pipefail
cd "$(dirname "$0")"
DEPS=${DEPS:?set DEPS to the deps folder}
OUT=build
rm -rf $OUT && mkdir -p $OUT/gen $OUT/classes $OUT/apk
aapt package -f -m -J $OUT/gen -M app/AndroidManifest.xml -S app/res -A app/assets -I $DEPS/android.jar -F $OUT/apk/res.apk
javac -nowarn --release 8 -encoding UTF-8 -cp $DEPS/android.jar:$DEPS/shizuku-rl.jar -d $OUT/classes \
  $(find app/src $OUT/gen -name '*.java') 2>&1 | grep -v -e '^warning' -e 'warnings$' || true
test -f $OUT/classes/io/gametuner/MainActivity.class
dalvik-exchange --dex --min-sdk-version=26 --output=$OUT/apk/classes.dex $OUT/classes $DEPS/shizuku-rl.jar
cp $OUT/apk/res.apk $OUT/unsigned.apk
(cd $OUT/apk && zip -q ../unsigned.apk classes.dex)
zipalign -f -p 4 $OUT/unsigned.apk $OUT/aligned.apk
apksigner sign --ks signing/debug.keystore --ks-pass pass:android --ks-key-alias gametuner \
  --out dist/STAGE-ZTUNE.apk $OUT/aligned.apk
apksigner verify --print-certs dist/STAGE-ZTUNE.apk | head -2
# version file the app checks for updates: "<versionCode> <versionName>"
sed -n 's/.*android:versionCode="\([0-9]*\)".*/\1/p' app/AndroidManifest.xml | head -1 > $OUT/vc
sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/AndroidManifest.xml | head -1 > $OUT/vn
echo "$(cat $OUT/vc) $(cat $OUT/vn)" > dist/version.txt
