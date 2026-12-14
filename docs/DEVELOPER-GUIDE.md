# Developer Guide — دليل التطوير

## القواعد

1. كل نظام أساسي له اختبارات (`cargo test`)، واختبارات حية بوابة `ONYX_LIVE_TESTS=1`.
2. لا أرقام إصدارات ثابتة داخل المنطق — كل شيء من manifest الرسمي أو ملف قواعد قابل للتحديث (`onyx-javaruntime`).
3. لا أزرار وهمية في الواجهة: كل أمر Tauri يقابل دالة حقيقية في `crates/*`.
4. ملفات المستخدم لا تُحذف أبداً — تنقل إلى `.onyx-trash`.

## إضافة ميزة جديدة

1. المنطق في crate مناسبة (`crates/onyx-*`) مع اختبار وحدة.
2. أمر Tauri في `app/src-tauri/src/commands.rs` + تسجيله في `lib.rs`.
3. صفحة/زر في `ui/src/pages/*` يستدعي `invoke("command_name")` بالاسم نفسه.

## اختبارات حية

```powershell
$env:ONYX_LIVE_TESTS="1"
cargo test -p onyx-versions --features live-tests --test live        # Mojang manifest + version json
cargo test -p onyx-launch --features live-tests --test fabric_install   # تثبيت Fabric Meta (اختياري)
cargo test -p onyx-launch --features live-tests --test fabric_launch    # إقلاع Fabric حي (ONYX_FABRIC_LAUNCH=1)
```

## بناء المحمّل (ONYX Native Loader)

```powershell
powershell -ExecutionPolicy Bypass -File scripts/verify-loader.ps1
# SelfTest: 133 اختبار داخل loader/build/selftest
```

المحمّل يُدمج عند الإطلاق عند توفر `onyx-loader-bootstrap.jar` في `runtimes/onyx-loader/` — الأمر `loader_status` يعكس الحالة.

## اختبار إقلاع Vanilla حقيقي (اختياري — ثقيل)

```powershell
$env:ONYX_LIVE_TESTS="1"
cargo test -p onyx-launch --features live-tests --test real_launch -- --nocapture
```

ينزّل نسخة كاملة في مجلد مؤقت ويقلع اللعبة ثم يوقفها.
