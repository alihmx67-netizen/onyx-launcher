# Installation Guide — دليل التثبيت والتشغيل

## للمستخدم النهائي

1. نزّل المثبّت الجاهز: `target/release/bundle/nsis/ONYX Launcher_2.0.0_x64-setup.exe` (يُنتج بـ `scripts/build-all.ps1 -Release`).
2. شغّل التطبيق — يعمل بلا حساب مايكروسوفت (وضع Offline متاح)، أو اربط حسابك من صفحة Account.
3. من صفحة Versions اختر نسخة → Install، ثم من Instances أنشئ Instance واضغط Play.

> تثبيت أول نسخة يحتاج إنترنت (تنزيل العميل + المكتبات + الأصول من سيرفرات Mojang مع تحقق SHA-1).

## للمطور

المتطلبات: Rust 1.90+، Node 20+، JDK 21+ (للمحمّل والـ SDK).

```powershell
cargo test                                   # كل النواة (بلا واجهة)
powershell -ExecutionPolicy Bypass -File scripts/verify-loader.ps1   # بناء المحمّل + SelfTest
cd ui; npm ci; npm run build; cd ..
cargo build -p onyx-tauri --release          # التطبيق الكامل + مثبت NSIS
```

## متغيرات البيئة

| المتغير | الوظيفة |
| --- | --- |
| `ONYX_HOME` | مجلد بيانات ONYX (افتراضي: `%APPDATA%\onyx`) |
| `ONYX_STORE_BASE_URL` | عنوان خدمة المتجر (اختياري) |
| `ONYX_LIVE_TESTS=1` | تفعيل اختبارات الشبكة الحية |

## استكشاف الأخطاء

- سجل اللانشر: `%APPDATA%\onyx\logs\onyx-latest.log`
- سجل اللعبة: داخل مجلد الـ Instance `logs/onyx-game.log`
- صفحة Diagnostics داخل التطبيق تحلل الأعطال وتقترح إصلاحاً.
