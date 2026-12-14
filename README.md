# ONYX Launcher — منصة Minecraft متكاملة (بناء جديد كلياً)

منصة **ONYX** من الصفر: لانشر سطح مكتب (Tauri 2 + Rust) + **محمّل مودات أصلي** (ONYX Native Loader, Java) + **Modding API** + **SDK وCLI** + متصفح Modrinth + مدير Instances + إنشاء سيرفرات + محرك أداء + تشخيص أعطال — بواجهة عربية/إنجليزية RTL.

> هذا المستودع بنية جديدة مستقلة بلا أي كود من لانشرات أخرى. الحالة الصادقة لكل نظام موثقة في [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

## البنية

```
onyx-launcher/
├── crates/                 # نواة Rust (14 وحدة، 61+ اختبار)
│   ├── onyx-core           # الأخطاء، المسارات، التسجيل، أدوات
│   ├── onyx-http           # HTTP: UA، إعادة محاولة، حدود طلب لكل خدمة
│   ├── onyx-download       # تنزيل قابل للاستئناف + SHA-1/256/512 + تقدم
│   ├── onyx-versions       # manifest Mojang الرسمي + تحليل + تثبيت كامل
│   ├── onyx-javaruntime    # كشف Java + تنزيل Temurin تلقائياً لكل إصدار
│   ├── onyx-instances      # Instances على SQLite (نسخ/تصدير/نسخ احتياطي)
│   ├── onyx-launch         # بناء أمر الإطلاق + Fabric/Quilt الرسمية + مراقبة
│   ├── onyx-modrinth       # API v2: بحث/إصدارات/اعتماديات/حزم .mrpack
│   ├── onyx-mods           # onyx.mod.json + تعارضات + تفعيل/تعطيل (Trash)
│   ├── onyx-auth           # Microsoft Device Code → XBL → XSTS → MC + Offline
│   ├── onyx-servers        # Vanilla/Paper/Fabric + EULA + Console + Backup
│   ├── onyx-performance    # كشف العتاد + أنماط JVM (Potato→Ultra)
│   ├── onyx-diagnostics    # تحليل أعطال + إصلاح بلا حذف ملفات المستخدم
│   └── onyx-store          # طبقة تكامل المتجر (URL مهيأ خارجياً)
├── loader/                 # ONYX Native Loader (Java, Gradle) — 25 نظاماً
├── api/                    # ONYX Modding API (Java): 20 حدثاً + Registry...
├── sample-mods/            # أول مود ONYX جاهز
├── sdk/                    # onyx-cli + onyx-sdk-lib (init/build/validate/package)
├── app/src-tauri/          # الغلاف: 53 أمراً يربط كل شيء
├── ui/                     # React + TS: 22+ صفحة، عربي RTL
└── scripts/                # بناء/تحقق (Loader, sample mod)
```

## البدء السريع (تطوير)

```powershell
# 1) نواة Rust — اختبارات كاملة
cargo test

# 2) محمّل ONYX الأصلي (بلا Gradle — javac/java فقط)
powershell -ExecutionPolicy Bypass -File scripts/verify-loader.ps1

# 3) واجهة المستخدم
cd ui; npm ci; npm run build; cd ..

# 4) تشغيل اللانشر (dev)
cd app; npx --yes @tauri-apps/cli@^2 dev; cd ..
```

## أوامر الـ SDK

```bash
onyx mod init my_first_mod --template basic
onyx mod build --dir my_first_mod
onyx mod validate --dir my_first_mod
onyx mod package --dir my_first_mod
```

## ما يعمل الآن فعلياً (مُختبَر)

- **ONYX Native على كل أجيال Minecraft**: مسح حي حقيقي يقلع اللعبة الفعلية عبر المحمّل الأصلي على 1.5.2، 1.6.4، 1.7.10، 1.8.9، 1.12.2، 1.16.5، 1.17.1، 1.19.4، 1.20.1، 1.21.4 (`crates/onyx-launch/tests/native_matrix.rs`).
- المنصة كلها (محمّل + API + عميل) **Java 8 bytecode**: نفس الجرة تعمل على Java 8 حتى 25.
- سحب بيانات النسخ من Mojang الرسمي وتثبيت أي نسخة (عميل + مكتبات + أصول + natives) بتحقق SHA-1، ووسائط كل نسخة تُقرأ من ملفها الرسمي (الصيغ القديمة والحديثة).
- اختيار Java من ملف النسخة نفسه + تنزيل Corretto/Adoptium تلقائياً.
- **عميل ONYX داخل اللعبة**: overlay مرسوم فوق نافذة اللعبة على كل إصدار (CPS/Keystrokes حقيقية، Click GUI بـ Right Shift، 6 ثيمات) + صفحة **العميل** في اللانشر للتحكم به.
- Modrinth: بحث/تثبيت/اعتماديات/حزم .mrpack.
- **كتالوج مودات منسّق من المالك**: ملف JSON ثابت + تحقق SHA-256 وبيانات الـ jar وتحقق التوافق مع المثيلة، وتثبيت آمن لا يستبدل نسخة عاملة قبل نجاح التنزيل. بلا بيانات وهمية: بلا عنوان كتالوج تظهر حالة إعداد صادقة.
- **تصدير ONYX Native إلى لانشرات أخرى** (مثل Fabric): زر "تصدير إلى لانشر خارجي" + مثبّت مستقل في `installer/`.
- **تحديثات موقّعة رقمياً**: نافذة تحديث في منتصف الشاشة، تحميل موقّع، ولوحة مالك مستقلة (`admin/`) تنشر الموجز دون أي وصول لحسابات اللاعبين.
- تسجيل الدخول بحساب Microsoft بمعرّف اللانشر الرسمي المدمج `00000000402b5328` (بدون أي تسجيل تطبيق) + حسابات Offline.

## قرار المنتج

**ONYX Native هو الافتراضي** — مع **Fabric كمحمّل ثانوي اختياري** لمن يحتاج نظام مودات Fabric. Quilt / Forge / NeoForge غير مدعومة حالياً.

## واجهة اللانشر

نظيفة بأسلوب Lunar: شريط جانبي هادئ، بطاقة اللاعب برأس سكن ثلاثي الأبعاد يدور، شاشة إقلاع بمكعب 3D وتقدّم حقيقي، صفحة العميل، شعار جوهرة أونيكس 3D.
## ما يحتاج طبقة لاحقة (بصراحة)

- **Forge/NeoForge**: متعطّل بوضوح حتى إنجاز Installer integration (لا نطلع على ملفات نصف جاهزة).
- **Game Adapter للأحداث داخل اللعبة**: أحداث Loader/API تعمل على مستوى المحمّل؛ ربطها بأحداث محرك اللعبة (ticks/players) طبقة مستقلة موثقة في `loader/README.md`.
- **المتجر**: يحتاج عنوان خدمة حقيقي عبر `ONYX_STORE_BASE_URL` — الواجهة تعرض حالة "غير مهيأ" صادقة.

## الوثائق

| الملف | المحتوى |
| --- | --- |
| [docs/INSTALLATION.md](docs/INSTALLATION.md) | تثبيت/تشغيل من الصفر |
| [docs/DEVELOPER-GUIDE.md](docs/DEVELOPER-GUIDE.md) | بناء كل وحدة + إضافة ميزة |
| [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) | جدول حالة كل نظام (صادق) |
| [loader/docs/ONYX-MOD-FORMAT.md](loader/docs/ONYX-MOD-FORMAT.md) | مواصفة onyx.mod.json |
| [docs/MICROSOFT-AUTH.md](docs/MICROSOFT-AUTH.md) | إعداد تسجيل التطبيق |
| [docs/STORE-INTEGRATION.md](docs/STORE-INTEGRATION.md) | عقد تكامل المتجر |
| [docs/UPDATES.md](docs/UPDATES.md) | التحديثات الموقعة ولوحة النشر |
| [docs/MOD_CATALOG.md](docs/MOD_CATALOG.md) | كتالوج المودات المنسّق وبنية الملف و R2 |
| [docs/TESTING-REPORT.md](docs/TESTING-REPORT.md) | نتائج الاختبارات الفعلية |
