# Compatibility Status — جدول حالة الأنظمة (صادق 100%)

آخر تحديث: بناء ONYX 2.0.0

## إدارة النسخ والإقلاع

> **قرار المنتج**: ONYX Native هو المحمّل الافتراضي والأساسي فوق Vanilla. **Fabric محمّل ثانوي اختياري** لمن يحتاج نظام مودات Fabric، ويتكامل مع نفس مسار التثبيت المتحقق. Quilt / Forge / NeoForge غير مدعومة وترفض برسالة واضحة.

| النظام | الحالة | الدليل |
| --- | --- | --- |
| Manifest الرسمي Mojang | ✅ يعمل | اختبار حي `onyx-versions/tests/live.rs` |
| تثبيت Vanilla (client+libs+assets+natives) | ✅ يعمل | `install.rs` + تحقق SHA-1 |
| اختيار Java لكل إصدار | ✅ يعمل | قواعد `java-rules.json` + كشف النظام |
| تنزيل Java (Corretto/Adoptium) | ✅ يعمل | مُثبت بالتنزيل الفعلي (Java 8) |
| إطلاق Vanilla حقيقي | ✅ **مُثبت بالإقلاع الحي**: 1.8.9 قامت بالكامل (`Setting user`، 35 سطر سجل) |
| **ONYX Native على عدة إصدارات** | ✅ **مُثبت بالإقلاع الحي**: 1.8.9 + 1.12.2 — المحمّل يمتلك العملية، المودات اكتمل تحميلها `failed: 0` داخل اللعبة، واللعبة أنشأت عالماً (`Saving chunks`) — اختبار `native_multi_version.rs` |
| **توافق Java عبر الأجيال** | ✅ المنصة والعميل class v52 (Java 8 bytecode) — نفس الجرة على Java 8 حتى 25 (إقلاع حي على JRE 8u51 + JDK 25) |
| **Fabric (اختياري)** | ✅ **مُثبت بالإقلاع الحي**: تثبيت Fabric Meta 0.20.1 على 1.21.4، دمج `inheritsFrom` وإزالة تكرار ASM، ثم إقلاع اللعبة عبر KnotClient — اختبارا `fabric_install.rs` و`fabric_launch.rs` |
| Quilt / Forge / NeoForge | ❌ غير مدعومة — ترفض برسالة واضحة |

## ONYX Native Loader

| النظام | الحالة |
| --- | --- |
| Discovery / Metadata / Validator | ✅ (ضمن 133 SelfTest) |
| Dependency Resolver (طوبولوجي + دورات) | ✅ |
| Parent-last ClassLoader + حجب net.minecraft | ✅ |
| Jar-in-Jar (nested) + dedupe SHA-256 | ✅ |
| EventBus (أولويات/إلغاء/عزل) | ✅ |
| ASM Access Transformer (9.7 حقيقي) | ✅ |
| Crash isolation + تقارير | ✅ |
| **رسم فوق نافذة اللعبة على كل الإصدارات (overlay)** | ✅ **UpdateLayeredWindow مثبت بالبكسل** (فريق العميل: لون الثيم قُرأ من الشاشة نفسها) |
|_mappings Tiny v2 (قراءة) | ✅ قارئ؛ التكامل مع mappings اللعبة phase لاحق |
| **ربط أحداث اللعبة الداخلية (Game Adapter)** | ⏳ موثق كطبقة مستقلة |

## الحسابات

| النظام | الحالة |
| --- | --- |
| Offline accounts | ✅ |
| Microsoft sign-in (official launcher client ID) | ✅ مدمج `00000000402b5328` عبر `login.live.com` — تسجيل حي ناجح |
| XBL → XSTS → MC Services | ✅ مُختبر حياً (اسم + UUID + سكن + كاب) |
| Token storage (OS keyring) | ✅ مع تدهور آمن إن غاب keyring |

## Modrinth

| النظام | الحالة |
| --- | --- |
| بحث/تفاصيل/إصدارات | ✅ (UA مناسب + cache + حد طلب) |
| تثبيت مود + اعتماديات | ✅ |
| حزم .mrpack | ✅ (حماية مسارات + SHA) |
| Forge packs | ⏳ تتبع حالة Forge |

## السيرفرات

| النظام | الحالة |
| --- | --- |
| Vanilla / Paper / Fabric | ✅ مع بوابة EULA صريحة |
| Forge / NeoForge | ⏳ كما أعلاه |

## الأداء والمتجر

| النظام | الحالة |
| --- | --- |
| كشف العتاد + أنماط RAM/JVM | ✅ (بلا ادعاءات FPS وهمية) |
| مراقبة العملية (CPU/RAM) | ✅ (GPU لكل عملية: غير متوفر — يظهر None بصدق) |
| ONYX Store | ⏳ يحتاج `ONYX_STORE_BASE_URL` حقيقي — الواجهة تعرض تعليمات |
