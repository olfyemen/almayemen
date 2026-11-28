#!/usr/bin/env bash
# يبني ملف APK بدون Gradle — يتطلب: aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 و JDK
set -euo pipefail
cd "$(dirname "$0")"
SDK_JAR=${SDK_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
OUT=build; rm -rf $OUT; mkdir -p $OUT/gen $OUT/classes $OUT/apk/assets
# نسخ واجهة التطبيق إلى assets
cp ../index.html $OUT/apk/assets/
if [ "${EDITION:-public}" = "private" ]; then
  # النسخة الخاصة: القالب العام + بيانات الخطة المشفّرة (تُفك بكلمة السر داخل التطبيق)
  cat ../seed.js ../private/seed-private.enc.js > $OUT/apk/assets/seed.js
  APK_OUT=${APK_OUT:-../khotati-private.apk}
else
  cp "${SEED:-../seed.js}" $OUT/apk/assets/seed.js
fi
aapt package -f -M AndroidManifest.xml -S res -I "$SDK_JAR" -J $OUT/gen -F $OUT/unsigned.apk -A $OUT/apk/assets
javac -source 8 -target 8 -nowarn -encoding UTF-8 -bootclasspath "$SDK_JAR" -d $OUT/classes $(find src $OUT/gen -name '*.java') 2>&1 | { grep -v "^Picked up\|^Note:\|warning" || true; }; test -f $OUT/classes/com/olfyemen/khotati/MainActivity.class
dalvik-exchange --dex --output=$OUT/classes.dex $OUT/classes
(cd $OUT && aapt add unsigned.apk classes.dex >/dev/null)
zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk
KS=${KEYSTORE:-khotati.keystore}
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass khotati123 -keypass khotati123 -alias khotati \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Khotati, O=olfyemen, C=YE" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-pass pass:khotati123 --key-pass pass:khotati123 --ks-key-alias khotati \
  --out "${APK_OUT:-../khotati.apk}" $OUT/aligned.apk
apksigner verify "${APK_OUT:-../khotati.apk}" && echo "✅ تم: ${APK_OUT:-planner/khotati.apk}"
