# ONYX Mod Format — `onyx.mod.json`

صيغة مودات ONYX الرسمية. الملف يجب أن يكون **في جذر الـ jar** بالاسم الدقيق `onyx.mod.json`.

*The official ONYX mod format. The file must live at the **jar root** under the exact name `onyx.mod.json`.*

## مثال كامل / Full example

```json
{
  "id": "onyx_first_mod",
  "name": "ONYX First Mod",
  "version": "1.0.0",
  "description": "The first sample mod for the ONYX native loader.",
  "authors": ["ONYX Team"],
  "website": "https://example.invalid/onyx-first-mod",
  "minecraft_versions": ">=1.20.0 <1.22.0,2.x",
  "loader_version": ">=1.0.0 <2.0.0",
  "java_versions": ">=17 <26",
  "dependencies": {
    "required": [
      { "id": "onyx_core", "version": ">=1.0.0" }
    ],
    "optional": [
      { "id": "onyx_maps", "version": "1.x" }
    ],
    "incompatible": [
      { "id": "legacy_compat", "version": "*" }
    ]
  },
  "environment": "both",
  "entrypoints": {
    "main": ["com.example.firstmod.FirstMod"],
    "client": ["com.example.firstmod.FirstModClient"],
    "server": ["com.example.firstmod.FirstModServer"],
    "prelaunch": ["com.example.firstmod.FirstModPrelaunch"]
  },
  "events": {
    "listens": ["OnGameStart", "OnPlayerJoin", "OnChatMessage"],
    "commands": ["hello"]
  },
  "transformations": {
    "access": ["net/minecraft/world/World", "net/minecraft/world/World#time"],
    "classinfo": ["com/example/firstmod/FirstMod"]
  },
  "permissions": ["network.outbound", "filesystem.config"],
  "license": "MIT",
  "icon": "assets/onyx_first_mod/icon.png"
}
```

## الحقول / Fields

| Field | Type | Required | Rules |
|---|---|---|---|
| `id` | string | ✅ required | يطابق `^[a-z][a-z0-9_-]{1,63}$` — رقم خاطئ = رفض |
| `name` | string | ✅ required | اسم بشري |
| `version` | string | ✅ required | يُحلَّل كنسخة (`1.0.0`, `2.1.0-beta`, `25`) |
| `description` | string | ⚠️ warning | يوصف المود |
| `authors` | string[] | optional | قائمة أسماء |
| `website` | string | optional | رابط |
| `minecraft_versions` | string \| string[] | ⚠️ warning | نطاق نسخ اللعبة (انظر القواعد)؛ القائمة تُدمج بفواصل (OR) |
| `loader_version` | string \| string[] | ⚠️ warning | نطاق إصدار ONYX loader API (`1.0.0` حالياً) |
| `java_versions` | string \| string[] | optional | نطاق إصدارات Java المطلوبة |
| `dependencies` | object | optional | `required`/`optional`/`incompatible` — كل عنصر `{id, version}` |
| `environment` | string | ⚠️ warning | `client` \| `server` \| `both` (افتراضي `both` مع تحذير) |
| `entrypoints` | object | optional | مفاتيح مسموحة فقط: `main`, `client`, `server`, `prelaunch`؛ كل قيمة قائمة أسماء كلاسات يجب أن توجد في الـ jar وأن تطبّق `OnyxModInitializer` |
| `events` | object | optional | بيانات وصفية حرة (توثيقية اليوم) |
| `transformations` | object | optional | `access` (ASM) / `classinfo` (no-ASM) — انظر الأسفل |
| `permissions` | string[] | optional | تصريحات معلنة (توثيقية اليوم) |
| `license` | string | ⚠️ warning | رخصة المود |
| `icon` | string | optional | مسار أيقونة داخل الـ jar |

حقول غير معروفة على المستوى الأعلى → **تحذير** (لا رفض).

## قواعد النطاقات / Version range grammar (no external semver library)

```
spec        := alternative ( "," alternative )*        # فاصلة = OR
alternative := clause ( whitespace clause )*           # مسافة = AND
clause      := "*" | wildcard | comparator version | version
wildcard    := digits ( "." ( digits | "x" | "X" | "*" ) )+    # 1.x, 1.2.x, 1.*
comparator  := ">=" | "<=" | "!=" | ">" | "<" | "=" | "=="
```

- نسخة مجردة `1.0.0` = تطابق تام (exact).
- `*` = أي شيء.
- `1.x` = `>=1.0.0` و `<2.0.0` (wildcard على الجزء الأخير).
- المقارنة: أجزاء رقمية (الناقص = 0) ثم لاحقة نصية (`1.0.0` > `1.0.0-beta`؛ لاحقتان تُقارنان نصياً).

أمثلة: `1.0.0` · `>=1.2.0` · `<2.0.0` · `>=1.0.0 <2.0.0` · `1.x` · `*` · `1.0.0,2.0.0` · `!=1.5.0`

## صحة الـ Validator (يرفض / يحدّر)

**Errors (رفض المود):** حقول مطلوبة ناقصة (`id`/`name`/`version`) · id لا يطابق النمط · نسخة غير قابلة للتحليل ·
نطاق غير قابل للتحليل (`minecraft_versions`/`loader_version`/`java_versions`) · كلاس entrypoint غير موجود في الـ jar ·
كلاس entrypoint باسم غير صالح · تكرار mod id · اعتماد بنفسه `incompatible` · إصدار اعتماد غير قابل للتحليل.

**Warnings (قبول مع تحذير):** `description`/`license` ناقصة · نطاقات ناقصة (تُفترض `*`) · `environment` ناقص ·
مفاتيح غير معروفة · نوع transformation غير معروف · اعتماد optional على النفس.

**خارج الـ validator (أنظمة مستقلة):** بيئة خاطئة (SideDetection) · تعارض إصدارات اللعبة/المحمّل (VersionCompatibilityManager) ·
Java غير كافية (RuntimeCompatibilityValidation) · مود مفقود/تعارض/دورة (DependencyResolver) · id مكرر أو حزمة مشتركة (ModConflictDetection).

## Jar-in-Jar

مجلد `META-INF/jars/*.jar` داخل jar المود → يُستخرج إلى `.onyx-cache/jij/` ويُضاف إلى classpath المود.
المحتوى المتطابق (SHA-256) يُستخرج مرة واحدة؛ نفس id بمحتوى مختلف = تسجيل تعارض مع بقاء نسخ معزولة.

## Transformations

```json
"transformations": {
  "access":    ["net/minecraft/world/World", "net/minecraft/world/World#time"],
  "classinfo": ["com/example/firstmod/FirstMod"]
}
```

- `access` (يتطلب ASM 9.7 في `loader/libs/`): `fully/qualified/Class` → الكلاس يصبح public وبدون final؛
  `fully/qualified/Class#member` → الحقل/الطريقة بالاسم تصبح public بدون final/private/protected.
  **ملاحظة:** ASM 9.7 يقرأ class files حتى Java 23 (v67) — رجّع مودك بـ `--release 21` أو استخدم ASM أحدث.
- `classinfo` (بدون ASM): يمسح ترويسة الكلاس (magic/version/access) ويسجّلها دون تعديل.
- تعديل الـ bytecode يتم حصراً عبر `ClassReader → ClassNode → ClassWriter` — لا كتابة bytecode يدوياً.

## التحقق الأمني

ملف اختياري `mods/.onyx-manifest.json`:

```json
{ "jars": { "my-mod.jar": "<sha256-hex>" } }
```

إن وُجد: كل jar يجب أن يكون مُدرجاً بـ SHA-256 مطابق وإلا يُرفض بتحذير أمني.
إن لم يوجد: تحذير صريح أن المودات **كود Java غير موثوق** وتعمل بكامل صلاحيات JVM.
