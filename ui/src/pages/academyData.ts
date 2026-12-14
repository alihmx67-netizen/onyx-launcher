/** ONYX Academy — 10 real lessons, authored content (no lorem ipsum). */

export interface Bilingual {
  ar: string;
  en: string;
}

export interface Lesson {
  id: string;
  minutes: number;
  level: Bilingual;
  title: Bilingual;
  summary: Bilingual;
  explanation: Bilingual;
  code: string;
  expected: Bilingual;
  mistakes: Bilingual[];
}

export const LESSONS: Lesson[] = [
  {
    id: "what-mods",
    minutes: 4,
    level: { ar: "مبتدئ", en: "Beginner" },
    title: { ar: "ما هي المودات؟", en: "What are mods?" },
    summary: {
      ar: "مقدمة عن معنى المود وأنواعه وكيف يعمل داخل اللعبة.",
      en: "An introduction to what a mod is, its kinds, and how it runs inside the game.",
    },
    explanation: {
      ar: "المود (Modification) هو كود يضيف محتوى أو سلوكاً جديداً للعبة دون تعديل ملفاتها الأصلية: عناصر جديدة، كتل، كائنات، أنظمة تقدم، أو حتى تغييرات في الأداء. تُحزم المودات عادة في ملف واحد تضعه في مجلد mods داخل مثيلتك، فيحمّلها المحمّل عند إقلاع اللعبة.\n\nأنواعها الشائعة: مودات محتوى (عناصر وكتل)، مودات سلوك (ميكانيكيات وواجهات)، مودات أداء (تحسين الذاكرة والرسم)، ومكتبات (كود مشترك تعتمد عليه مودات أخرى).\n\nقاعدة مهمة: المود كود مكتوب من أشخاص آخرين. ثبّت من مصادر موثوقة فقط (مثل Modrinth) واقرأ الوصف والتعليقات، وافحص قائمة التبعيات قبل التثبيت.",
      en: "A mod (modification) is code that adds new content or behavior to the game without touching its original files: items, blocks, entities, progression systems, or even performance changes. Mods are usually packaged as a single file placed in the instance's mods folder, and the loader loads them when the game starts.\n\nCommon kinds: content mods (items and blocks), behavior mods (mechanics and interfaces), performance mods, and libraries (shared code other mods depend on).\n\nImportant rule: a mod is code written by other people. Install from trusted sources only (like Modrinth), read the description and comments, and check the dependency list before installing.",
    },
    code: `// onyx.mod.json — هوية أي مود
{
  "id": "my_first_mod",
  "name": "My First Mod",
  "version": "0.1.0",
  "entry": "src/main.rs",
  "environment": "both",
  "dependencies_required": []
}`,
    expected: {
      ar: "عند إقلاع المثيلة يقرأ المحمّل onyx.mod.json ويعرف اسم المود ونقطة دخوله وتبيئته، ثم يظهر في قائمة المودات داخل صفحة المودات في ONYX.",
      en: "When the instance starts, the loader reads onyx.mod.json to learn the mod's name, entry point and environment, then it appears in the Mods page inside ONYX.",
    },
    mistakes: [
      { ar: "تحميل مودات من مواقع مجهولة المصدر بدل Modrinth أو مصادر موثوقة.", en: "Downloading mods from unknown websites instead of Modrinth or trusted sources." },
      { ar: "وضع ملف المود في مجلد خاطئ (مثلاً خارج مجلد mods).", en: "Putting the mod file in the wrong folder (outside the mods folder)." },
      { ar: "خلط مودات مبنية لإصدار لعبة مختلف مع مثيلتك.", en: "Mixing mods built for a different game version into your instance." },
    ],
  },
  {
    id: "what-loader",
    minutes: 5,
    level: { ar: "مبتدئ", en: "Beginner" },
    title: { ar: "ما هو الـ Loader؟", en: "What is a loader?" },
    summary: {
      ar: "المحمّل هو الجسر الذي يحقن كودك في اللعبة ويمنحها نقاط وصول آمنة.",
      en: "The loader is the bridge that injects your code into the game and gives it safe entry points.",
    },
    explanation: {
      ar: "اللعبة الأصلية (Vanilla) لا تعرف معنى المودات. المحمّل هو طبقة صغيرة تُثبَّت مع المثيلة وتتولى ثلاث مهام: حقن كود المودات في دورة حياة اللعبة في اللحظة الصحيحة، توفير واجهات API آمنة للتفاعل مع اللعبة، وإدارة ترتيب التحميل والتبعيات بين المودات.\n\nفي ONYX تدعم المثيلات محمّلات: Vanilla (بلا مودات)، ONYX Native (محمّلنا الافتراضي مع ONYX SDK)، و Fabric (محمّل ثانوي اختياري لنظام مودات Fabric الواسع). Quilt و Forge و NeoForge غير مدعومة حالياً.\n\nمود مكتوب لمحمّل معين لا يعمل غالباً على محمّل آخر؛ لذلك تظهر صفحة Modrinth فلاتر المحمّل عند البحث، وتثبيت مودات Fabric يجب أن يكون داخل مثيلة Fabric.",
      en: "The vanilla game knows nothing about mods. A loader is a small layer installed with the instance that does three jobs: injecting mod code into the game's lifecycle at the right moment, providing safe APIs to interact with the game, and managing load order and dependencies between mods.\n\nIn ONYX, instances support the loaders: Vanilla (no mods), ONYX Native (our default loader with the ONYX SDK), and Fabric (an optional secondary loader for the wide Fabric mod ecosystem). Quilt, Forge and NeoForge are not supported yet.\n\nA mod written for one loader usually won't run on another; that's why the Modrinth page exposes loader filters when searching, and Fabric mods must be installed into a Fabric instance.",
    },
    code: `// في onyx.mod.json تخبر المحمّل ببيئتك ومن أخذت تبعياتك
{
  "id": "my_first_mod",
  "loader": "onyx",
  "environment": "both",
  "dependencies_required": []
}`,
    expected: {
      ar: "المثيلة تُنشأ بمحمّل محدد، ويظهر شعار المحمّل بجانب اسمها في صفحة المثيلات، وتُفلتر مودات Modrinth عليه تلقائياً.",
      en: "The instance is created with a chosen loader, its badge shows next to the name on the Instances page, and Modrinth mods are filtered against it automatically.",
    },
    mistakes: [
      { ar: "توقع أن يعمل مود Fabric داخل مثيلة Vanilla.", en: "Expecting a Fabric mod to run inside a Vanilla instance." },
      { ar: "نسيان أن محمّل ONYX يحتاج bootstrap (راجع صفحة المحمّلات).", en: "Forgetting that the ONYX loader needs a bootstrap (see the Loaders page)." },
      { ar: "تغيير المحمّل بعد تثبيت مودات مبنية له.", en: "Changing the loader after installing mods built for it." },
    ],
  },
  {
    id: "first-project",
    minutes: 6,
    level: { ar: "مبتدئ", en: "Beginner" },
    title: { ar: "أول مشروع مود", en: "Your first mod project" },
    summary: {
      ar: "أنشئ مشروعك من صانع المودات ثم افحصه قبل كتابة أي سطر.",
      en: "Create your project from the Mod Creator, then validate it before writing any code.",
    },
    explanation: {
      ar: "أسهل طريق لبدء مود هو أداة ONYX SDK. من صفحة صانع المودات اختر معرّفاً لاتينياً صغيراً (مثل my_first_mod)، وقالباً جاهزاً (basic_item مناسبة للبداية)، ولغة (rust)، ثم اضغط إنشاء المشروع. سينشئ SDK مجلداً كاملاً بملف الهوية onyx.mod.json وملف كود مصدري وهيكل assets.\n\nالخطوة الثانية دائماً: اضغط فحص (sdk_validate). الفحص يتحقق من صحة الهوية ووجود نقطة الدخول قبل أن تخسر وقتك في البناء. إن مر الفحص عدّل الكود ثم ابنِ (sdk_build).",
      en: "The easiest way to start a mod is the ONYX SDK. On the Mod Creator page pick a lowercase latin id (like my_first_mod), a starter template (basic_item is a good start), a language (rust), then hit Create Project. The SDK generates a full folder with the identity file onyx.mod.json, a source entry file and the assets structure.\n\nAlways step two: press Validate (sdk_validate). It checks the manifest and the entry point before you waste time on a build. When validation passes, edit the code, then Build (sdk_build).",
    },
    code: `# من صفحة صانع المودات في ONYX:
id:       my_first_mod
template: basic_item
lang:     rust

# الناتج:
my_first_mod/
├─ onyx.mod.json      # الهوية والبيانات الوصفية
├─ src/main.rs        # نقطة الدخول
└─ assets/            # النصوص والصور`,
    expected: {
      ar: "يعود أمر الإنشاء بمسار المشروع، ويُعبّأ حقل المجلد تلقائياً، ويقول الفحص: ok.",
      en: "The create command returns the project path, the folder field is auto-filled, and validation reports: ok.",
    },
    mistakes: [
      { ar: "استخدام معرّف بأحرف كبيرة أو مسافات (المعرّف يجب أن يكون lower_snake_case).", en: "Using an id with capitals or spaces (the id must be lower_snake_case)." },
      { ar: "كسر صيغة JSON عند تعديل onyx.mod.json يدوياً (فاصلة زائدة أو ناقصة).", en: "Breaking JSON syntax when hand-editing onyx.mod.json (a missing or extra comma)." },
      { ar: "البناء مباشرة دون فحص، فتضيع أخطاء بسيطة وقتاً طويلاً.", en: "Building without validating first, so trivial errors waste long build cycles." },
    ],
  },
  {
    id: "onyx-mod-json",
    minutes: 6,
    level: { ar: "مبتدئ", en: "Beginner" },
    title: { ar: "بنية onyx.mod.json", en: "The onyx.mod.json structure" },
    summary: {
      ar: "ملف الهوية هو أول ما يقرأه المحمّل: تعرّف على كل حقل فيه.",
      en: "The identity file is the first thing the loader reads: learn every field.",
    },
    explanation: {
      ar: "onyx.mod.json هو ملف تعريف المود. الحقول الأساسية:\n\n• id: معرّف فريد بحروف صغيرة — يجب أن يطابق اسم مجلد المشروع.\n• name: الاسم الظاهر للاعب.\n• version: إصدار المود بصيغة semver (0.1.0).\n• entry: مسار نقطة الدخول نسبةً لجذر المشروع.\n• environment: client أو server أو both — يحدد أين يعمل المود.\n• dependencies_required: مصفوفة معرّفات مودات يجب وجودها قبلك.\n\nأي حقل ناقص أو قيمة خاطئة تظهر مباشرة في فحص sdk_validate وفي شارة (فحص غير سليم) في صفحة المودات.",
      en: "onyx.mod.json is the mod's manifest. The core fields:\n\n• id: a unique lowercase id — it must match the project folder name.\n• name: the player-facing name.\n• version: the mod version in semver form (0.1.0).\n• entry: the entry-point path relative to the project root.\n• environment: client, server or both — where the mod runs.\n• dependencies_required: an array of mod ids that must exist before yours.\n\nAny missing field or bad value shows up immediately in sdk_validate and as a (validation failed) badge on the Mods page.",
    },
    code: `{
  "id": "ruby_gems",
  "name": "Ruby Gems",
  "version": "1.2.0",
  "entry": "src/main.rs",
  "environment": "both",
  "loader": "onyx",
  "dependencies_required": ["onyx_core"],
  "conflicts": ["fake_ruby"]
}`,
    expected: {
      ar: "يمر sdk_validate، ويظهر المود في صفحة المودات باسم Ruby Gems وإصدار 1.2.0 مع تبعيته onyx_core محسوبة.",
      en: "sdk_validate passes; the mod appears on the Mods page as Ruby Gems v1.2.0 with its onyx_core dependency accounted for.",
    },
    mistakes: [
      { ar: "id لا يطابق اسم مجلد المشروع — يرفضه المحمّل.", en: "id not matching the project folder name — the loader rejects it." },
      { ar: "entry يشير إلى ملف غير موجود (خطأ إملائي في المسار).", en: "entry pointing at a missing file (a typo in the path)." },
      { ar: "كتابة environment: both بينما المود يستدعي كلاسات عميل فقط — عطل عند الخادم.", en: "Setting environment: both while the mod calls client-only classes — crashes on the server." },
    ],
  },
  {
    id: "events",
    minutes: 7,
    level: { ar: "متوسط", en: "Intermediate" },
    title: { ar: "الأحداث (Events)", en: "Events" },
    summary: {
      ar: "الأحداث هي طريقة كودك للاستجابة لما يحدث داخل اللعبة.",
      en: "Events are how your code reacts to what happens inside the game.",
    },
    explanation: {
      ar: "بدل أن تحاول قراءة حالة اللعبة كل لحظة، تُشترك في أحداث يطلقها المحرك: بدء التهيئة، جاهزية العالم، انضمام لاعب، نقر لاعب على عنصر، دورة tick. تسجّل مستمعاً في التهيئة ويستدعيه المحمّل لحظة وقوع الحدث.\n\nالقواعد الذهبية: سجّل المستمعين أثناء on_init فقط (قبل جاهزية العالم)، واجعل كل مستمع سريعاً — أي عمل ثقيل داخل حدث tick يجمّد اللعبة، وأي عمل شبه ثقيل انقله لطابور مهام أو خيط منفصل إن سمحت الواجهة.\n\nلا تنسَ إلغاء الاشتراك عند تدمير المود (إن وفر SDK ذلك)، وإلا بقي مستمع يتصل بمورد ميت.",
      en: "Instead of polling the game's state every frame, you subscribe to events the engine raises: init started, world ready, player joined, item clicked, tick fired. You register a listener during init and the loader invokes it when the event happens.\n\nGolden rules: register listeners during on_init only (before the world is ready), and keep every listener fast — heavy work inside a tick event freezes the game, and anything semi-heavy should be queued or moved to another thread where the API allows.\n\nDon't forget to unsubscribe when your mod is destroyed (where the SDK provides it), otherwise a listener survives and touches a dead resource.",
    },
    code: `use onyx::prelude::*;

fn main_mod(ctx: &mut OnyxContext) {
    // يُستدعى مرة عند تهيئة المود
    ctx.on_init(|ctx| {
        ctx.log("ruby_gems: starting up");

        // مستمع حدث: انضمام لاعب
        ctx.on_event("player_join", |e| {
            ctx.broadcast(format!("welcome {}", e.player));
        });

        // مستمع tick — اجعله خفيفاً جداً
        ctx.on_tick(|_| {
            // لا عمليات قراءة ملفات هنا!
        });
    });
}`,
    expected: {
      ar: "في سجل اللعبة (صفحة التشغيل) تظهر رسالة ruby_gems: starting up عند الإقلاع، ورسالة ترحيب في الدردشة عند انضمام أي لاعب.",
      en: "In the game log (the Play page) you'll see ruby_gems: starting up at boot, and a chat welcome whenever a player joins.",
    },
    mistakes: [
      { ar: "تسجيل مستمعي أحداث بعد on_init — قد تفوتك أحداث مبكرة.", en: "Registering event listeners after on_init — early events are missed." },
      { ar: "عمليات ثقيلة (I/O، بناء قوائم كبيرة) داخل on_tick.", en: "Heavy work (I/O, big list building) inside on_tick." },
      { ar: "نسيان إلغاء الاشتراك فتبقى إشارات بعد انتهاء المود.", en: "Forgetting to unsubscribe, leaving live signals after the mod ends." },
    ],
  },
  {
    id: "custom-item",
    minutes: 8,
    level: { ar: "متوسط", en: "Intermediate" },
    title: { ar: "عنصر Item مخصص", en: "A custom item" },
    summary: {
      ar: "سجّل عنصراً جديداً بخصائصه: المعرّف، الاسم، النص، الحد الأقصى للتكدس.",
      en: "Register a new item with its own id, name, texture and stack size.",
    },
    explanation: {
      ar: "العنصر هو أبسط كائن تضيفه للعبة. تسجّله مرة واحدة في التهيئة عبر register_item وتعطيه: معرّفاً فريداً (يدخل في الأوامر والوصفات)، اسماً ظاهراً، نصّاً (texture) من مجلد assets، وحد أقصى للتكدس.\n\nنص العنصر ملف PNG صغير (عادة 16×16) تضعه في assets/textures/items/ وتشير إليه بمساره النسبي. مسار خاطئ لا يعطل اللعبة عادة لكنه يجعل العنصر يظهر ببطاقة بنفسجية-سوداء.\n\nبعد التسجيل يظهر العنصر في قائمة الإبداعي، ويمكن إعطاؤه بأمر: /give <player> ruby_gems:ruby — لاحظ بادئة المعرّف باسم مودك.",
      en: "An item is the simplest object you can add. Register it once during init via register_item, giving it: a unique id (used by commands and recipes), a display name, a texture from your assets folder, and a max stack size.\n\nThe texture is a small PNG (usually 16×16) placed in assets/textures/items/ referenced by its relative path. A wrong path usually doesn't crash the game, but the item renders as a purple-black placeholder card.\n\nAfter registration the item appears in the creative menu and can be granted with: /give <player> ruby_gems:ruby — note the id is prefixed with your mod id.",
    },
    code: `use onyx::prelude::*;

fn main_mod(ctx: &mut OnyxContext) {
    ctx.on_init(|ctx| {
        ctx.register_item(ItemSpec {
            id: "ruby",
            display_name: "Ruby",
            max_stack: 64,
            texture: "assets/textures/items/ruby.png",
            rarity: Rarity::Common,
        });
    });
}

// داخل اللعبة:
// /give Steve ruby_gems:ruby 64`,
    expected: {
      ar: "يظهر Ruby في تبويب الإبداعي، ويقبل التسلس حتى 64، ويُسحب بالأمر أعلاه.",
      en: "Ruby appears in the creative tab, stacks up to 64, and is granted by the command above.",
    },
    mistakes: [
      { ar: "مسار texture خاطئ فيظهر العنصر بلون بنفسجي-أسود.", en: "A wrong texture path makes the item render purple-black." },
      { ar: "id مكرر مع مود آخر (أو مع مودك نفسه) — تُرفع التعارضات في صفحة المودات.", en: "A duplicate id against another mod (or your own) — conflicts appear on the Mods page." },
      { ar: "max_stack = 0 أو قيمة سالبة — سلوك غير متوقع عند التسلسل.", en: "max_stack = 0 or a negative value — unexpected stacking behavior." },
    ],
  },
  {
    id: "building",
    minutes: 5,
    level: { ar: "متوسط", en: "Intermediate" },
    title: { ar: "البناء (Build)", en: "Building" },
    summary: {
      ar: "حوّل مشروعك إلى ملف مود جاهز للتثبيت في مجلد mods.",
      en: "Turn your project into a ready mod file for the mods folder.",
    },
    explanation: {
      ar: "البناء يحول مصادرك إلى حزمة موزعة. في SDK: اضغط بناء (sdk_build) على مجلد مشروعك. يعمل البناء على ثلاث خطوات: تحقق سريع من الهوية، تجميع الكود، ثم إخراج ملف الحزمة (عادة .onyxmod) في مجلد dist داخل المشروع.\n\nإن أخفق التجميع سترى رسالة الخطأ في نتيجة البناء نفسها — اقرأ أول خطأ فقط وعالجه ثم أعد البناء؛ الأخطاء اللاحقة غالباً نتاج الأول.\n\nبعد نجاح البناء: انسخ ملف الحزمة إلى مجلد mods داخل مثيلتك (أو ثبّته عبر صفحة المودات إن دعمت التثبيت اليدوي)، ثم أعد تشغيل اللعبة.",
      en: "Building turns your sources into a distributable package. In the SDK: press Build (sdk_build) on your project folder. It runs three steps: a quick manifest check, code compilation, then emits the package file (usually .onyxmod) into the project's dist folder.\n\nIf compilation fails you'll see the error in the build result itself — read only the first error, fix it, rebuild; later errors are usually fallout from the first.\n\nAfter a successful build: copy the package file into your instance's mods folder (or install it via the Mods page if manual install is supported), then restart the game.",
    },
    code: `# من صفحة صانع المودات:
dir:    C:\\dev\\my_first_mod
action: sdk_build

# الناتج الناجح:
ok: true
message: built 1 package
dist/my_first_mod-0.1.0.onyxmod

# ثم انسخه إلى:
<instance>/mods/my_first_mod-0.1.0.onyxmod`,
    expected: {
      ar: "يظهر ملف .onyxmod في مجلد dist، وبعد وضعه في mods وإعادة التشغيل يظهر المود في صفحة المودات بشارة فحص سليم.",
      en: "A .onyxmod file appears in dist; after placing it in mods and restarting, the mod shows on the Mods page with a valid badge.",
    },
    mistakes: [
      { ar: "البناء أثناء اللعبة تعمل ثم الاستغرب من عدم ظهور التغييرات — أعد التشغيل دائماً.", en: "Building while the game is running then wondering why changes don't show — always restart." },
      { ar: "تجاهل أخطاء التجميع والاستمرار (الباء يبني أحدث نسخة سليمة سابقاً فظنك نجاح).", en: "Ignoring compile errors and moving on (a stale ok build may be reused, faking success)." },
      { ar: "نسخ مجلد المشروع كله إلى mods بدل ملف الحزمة الناتج.", en: "Copying the whole project folder into mods instead of the built package file." },
    ],
  },
  {
    id: "common-errors",
    minutes: 6,
    level: { ar: "متوسط", en: "Intermediate" },
    title: { ar: "قراءة الأخطاء الشائعة", en: "Reading common errors" },
    summary: {
      ar: "معظم الأعطال لها ثلاثة أسباب فقط — تعلم قراءة أول أسطر من السجل.",
      en: "Most crashes come from just three causes — learn to read the first lines of the log.",
    },
    explanation: {
      ar: "عندما تعطل اللعبة، سجل التشغيل في صفحة التشغيل يصل فوراً ويمكنك فتح التشخيص بضغطة. أشهر ثلاثة أنماط:\n\n1) NoClassDefFound / missing dependency: مود يتطلب مكتبة غير مثبتة — الحل: ثبّت التبعية من صفحة Modrinth.\n2) Duplicate id / id conflict: مودان يحملان نفس المعرّف — الحل: أزل أحدهما.\n3) Unsupported loader / wrong version: المود مبني لمحمّل أو إصدار لعبة آخر — الحل: مثيلة بمحمّل مطابق.\n\nقاعدة القراءة: ابحث عن أول سطر فيه Exception أو SEVERE، ثم سطر caused by تحته — السبب الحقيقي يكون غالباً في أسطر caused by الأولى لا في آخر السجل.",
      en: "When the game crashes, the log lands instantly on the Play page and you can open Diagnostics with one click. The three most common patterns:\n\n1) NoClassDefFound / missing dependency: a mod needs a library that isn't installed — fix: install the dependency from the Modrinth page.\n2) Duplicate id / id conflict: two mods share an id — fix: remove one.\n3) Unsupported loader / wrong version: the mod targets another loader or game version — fix: an instance with the matching loader.\n\nReading rule: find the first line with Exception or SEVERE, then the caused by line under it — the true cause usually lives in the first caused by lines, not at the very bottom of the log.",
    },
    code: `[main/ERROR]: Failed to load mod ruby_gems
Caused by: missing dependency: onyx_core (required by ruby_gems)

# التشخيص يقول:
severity: high
cause:    missing dependency: onyx_core
suggestion: install onyx_core via Modrinth`,
    expected: {
      ar: "تحديد السبب من أول سطرين، وإصلاحه بتثبيت التبعية ثم إعادة التشغيل — زر الإصلاح في صفحة التشخيص قد يعالج بعض الحالات تلقائياً.",
      en: "You identify the cause from the first two lines, fix it by installing the dependency and restarting — the Repair button on the Diagnostics page can auto-fix some cases.",
    },
    mistakes: [
      { ar: "قراءة آخر سطر في السجل فقط — السبب الحقيقي غالباً أعلى.", en: "Reading only the last log line — the real cause is usually higher up." },
      { ar: "إعادة تشغيل عشوائية وتركيب مودات جديدة قبل فهم العطل.", en: "Randomly restarting and piling on new mods before understanding the crash." },
      { ar: "تجاهل قسم caused by في أثر الاستثناء.", en: "Ignoring the caused by section of the exception trace." },
    ],
  },
  {
    id: "packages-deps",
    minutes: 6,
    level: { ar: "متقدم", en: "Advanced" },
    title: { ar: "الحزم والتبعيات", en: "Packages and dependencies" },
    summary: {
      ar: "اعتمد على مودات الآخرين بأمان: أعلنها، وحدد التوافق، وتجنب الدوائر.",
      en: "Rely on other mods safely: declare them, pin compatibility, avoid cycles.",
    },
    explanation: {
      ar: "عندما يبنى مودك فوق مكتبة (مثل onyx_core) يجب أن تعلن ذلك في dependencies_required — وهذا ليس اختيارياً: المحمّل يستخدمها لترتيب التحميل (المكتبة تُهيأ قبلك) ولتحذير اللاعب عند نقصها.\n\nحدد نطاق التوافق إن سمح SDK بذلك (مثلاً onyx_core >=1.2 <2.0) حتى لا ينكسر مودك مع تحديث رئيسي للمكتبة. المودات المضمّنة (embedded) التي توصلها مع حزمتك لا تعلن كتبعيات خارجية.\n\nانتبه من الدوائر: لو اعتمد A على B وB على A فلا يستطيع المحمّل الترتيب — رف التعارضات في صفحة المودات (mods_conflicts) يكشف هذه الحالة قبل أن تصل للعبة.",
      en: "When your mod builds on a library (like onyx_core) you must declare it in dependencies_required — and that's not optional: the loader uses it for load order (the library initializes first) and to warn players when it's missing.\n\nPin a compatibility range where the SDK allows (e.g. onyx_core >=1.2 <2.0) so a major library update can't break you. Embedded mods you ship inside your package are not declared as external dependencies.\n\nWatch out for cycles: if A depends on B and B depends on A, the loader can't order them — the conflict report on the Mods page (mods_conflicts) surfaces this before it reaches the game.",
    },
    code: `{
  "id": "ruby_tools",
  "dependencies_required": ["onyx_core", "ruby_gems"],
  "conflicts": ["old_ruby_port"]
}`,
    expected: {
      ar: "المحمّل يهيئ onyx_core ثم ruby_gems ثم مودك، وصفحة المودات تعرض قائمة التبعيات المطلوبة لكل مود بجانب شارات التعارض.",
      en: "The loader initializes onyx_core, then ruby_gems, then yours; the Mods page lists every mod's required dependencies next to conflict badges.",
    },
    mistakes: [
      { ar: "تبعية دائرية (A→B→A) تعطّل الترتيب.", en: "A circular dependency (A→B→A) breaks load ordering." },
      { ar: "استخدام مكتبة دون الإعلان عنها — يعمل عندك وينكسر عند اللاعب.", en: "Using a library without declaring it — works on your machine, breaks for players." },
      { ar: "إزالة مكتبة بينما مودات أخرى ما زالت تعتمد عليها.", en: "Removing a library while other mods still depend on it." },
    ],
  },
  {
    id: "publishing",
    minutes: 7,
    level: { ar: "متقدم", en: "Advanced" },
    title: { ar: "النشر على Modrinth", en: "Publishing on Modrinth" },
    summary: {
      ar: "اجعل مودك قابلاً للاكتشاف والثقة: توثيق، ترخيص، وسجل إصدارات نظيف.",
      en: "Make your mod discoverable and trustworthy: docs, a license, and a clean version log.",
    },
    explanation: {
      ar: "النشر يحول مشروعك من تجربة شخصية إلى شيء يستعمله الآخرون. قبل الرفع:\n\n1) اكتب وصفاً واضحاً: ماذا يضيف المود، صوراً للعناصر، وتعليمات الاستخدام.\n2) اختر ترخيصاً صريحاً (MIT أو CC-BY أو غيره) — المود بلا ترخيص يصبح قانونياً رمادياً ولا يستطيع أحد استعمال كودك بأمان.\n3) ارفع إصداراً أول 0.1.0 وأصدر التحديثات بأرقام semver متزايدة مع ملاحظات إصدار قصيرة.\n4) حدد loaders و game_versions بدقة حتى تعمل فلاتر Modrinth معك.\n\nبعد النشر: تجاوب مع بلاغات الأخطاء، وأصدر إصلاحات صغيرة سريعة بدل تحديثات ضخمة نادرة.",
      en: "Publishing turns your project from a personal experiment into something others use. Before uploading:\n\n1) Write a clear description: what the mod adds, pictures of the items, and usage instructions.\n2) Pick an explicit license (MIT, CC-BY, etc.) — an unlicensed mod is legally gray and nobody can safely reuse your code.\n3) Release 0.1.0 first and ship updates as increasing semver numbers with short release notes.\n4) Set loaders and game_versions precisely so Modrinth's filters work for you.\n\nAfter publishing: respond to bug reports, and ship small fast fixes instead of rare giant updates.",
    },
    code: `{
  "id": "ruby_gems",
  "version": "1.2.0",
  "license": "MIT",
  "description": "Adds rubies, ruby tools and a gem workbench.",
  "loaders": ["onyx", "fabric"],
  "game_versions": ["1.21.1", "1.21"]
}`,
    expected: {
      ar: "صفحة مشروع نظيفة على Modrinth: وصف واضح، ترخيص ظاهر، إصدارات مطابقة للفلاتر، ويمكن للاعبين تثبيته من ONYX مباشرة عبر بحث Modrinth.",
      en: "A clean Modrinth project page: a clear description, a visible license, versions that match filters, and players can install it straight from ONYX via Modrinth search.",
    },
    mistakes: [
      { ar: "النشر دون ترخيص صريح.", en: "Publishing without an explicit license." },
      { ar: "وصف فارغ أو صور بلا سياق — لا يثق بك أحد.", en: "An empty description or context-free screenshots — nobody trusts it." },
      { ar: "تحديد game_versions خاطئة فلا يظهر مودك في فلاتر البحث.", en: "Wrong game_versions so your mod never shows up in search filters." },
    ],
  },
];
