# خطتي — Khotati

قالب مرن للخطة السنوية الهجرية والمتابعة الشخصية: أشهر وأهداف وعادات ومتابعات ومراجعات، مع تذكيرات وودجت ونسخ تلقائي في تطبيق أندرويد.

> **نسختان:** العامة قالب بلا بيانات شخصية. والخاصة تضيف خطة شخصية **مشفّرة** لا تُقرأ إلا بكلمة السر (تُطلب مرة واحدة على الجهاز).
> بناء الخاصة: `EDITION=private ./android/build.sh` — تعديل بياناتها: فكّها بـ `tools/seedcrypt.js dec`، عدّل، ثم أعد تشفيرها بـ `enc`.

## الملفات
| الملف | الوصف |
|---|---|
| `index.html` | التطبيق كاملاً (HTML + CSS + JS بدون مكتبات خارجية) |
| `seed.js` | القالب العام الأولي (يمكن استبداله بملف خاص عند البناء) |
| `khotati.apk` | تطبيق أندرويد — النسخة العامة |
| `khotati-private.apk` | النسخة الخاصة — بياناتها مشفّرة وتُفتح بكلمة سر |
| `private/seed-private.enc.js` | بيانات النسخة الخاصة مشفّرة (AES-256-GCM) |
| `tools/seedcrypt.js` | تشفير/فك بيانات النسخة الخاصة |
| `version.json` | رقم آخر إصدار — يقرؤه التطبيق للتنبيه بالتحديثات |
| `android/` | غلاف أندرويد (WebView) وسكربت البناء |

## تعديل الخطة الافتراضية
عدّل `seed.js` ثم أعد البناء. أو عدّل كل شيء من داخل التطبيق مباشرة.

## بناء الـ APK (لينكس)
```bash
sudo apt-get install -y android-sdk-platform-23 aapt apksigner zipalign dalvik-exchange default-jdk
./android/build.sh   # الناتج: planner/khotati.apk
```
يُوقَّع الـ APK بالمفتاح `android/khotati.keystore` نفسه في كل مرة، فيُثبَّت التحديث فوق النسخة القديمة دون فقدان البيانات.
عند كل تحديث ارفع `android:versionCode` في `android/AndroidManifest.xml` و`APP_VERSION` في `index.html` و`versionCode` في `version.json`.
