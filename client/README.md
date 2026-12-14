# ONYX Native Client (`onyx_client`)

المود الرسمي للعميل لمنصة ONYX، يعمل فوق **ONYX Native Loader** + **ONYX API**.
حزمة الجذر: `net.onyx.client` — الملفات في `src/main/java/...`، الاختبار الذاتي:
`net.onyx.client.selftest.OnyxClientSelfTest`.

---

## ⚠️ ملاحظة صادقة إلزامية / Honest status (read this first)

كل ما بُني هنا **يعمل على مستوى Client API + الاختبار الذاتي**:

- نظام الوحدات والإعدادات، عناصر HUD، محرر HUD، Click GUI، الثيمات، الإشعارات،
  البروفايلات، حفظ/استعادة JSON، قواعد الأداء — كلها **فعّالة ومختبَرة ذاتياً
  (192 فحصًا، كلها PASS)** عبر `RecordingRenderContext` و Event Bus حقيقي.

لكن:

- **الرسم الفعلي داخل نافذة Minecraft**: أصبح ممكناً الآن عبر **الـ overlay
  العابر للإصدارات** (قسم Cross-version overlay أدناه) — نافذة شفافة
  دائمة الأسبقية + خطافات إدخال عامة عبر JNA، بلا أي تعديل داخل اللعبة.
  يبقى `VanillaRenderAdapter` (الرسم داخل أنبوب رسم المحرك نفسه) موثقاً
  كخطوة لاحقة لمن يريد رسم HUD داخل الـ framebuffer بدل نافذة فوقه.
  أثناء عدم الربط: الـ adapter **يرفض الرسم** (`IllegalStateException`
  برسالة واضحة) ولا يرسم شيئاً زائفاً.
- **بيانات FPS/Ping/الإحداثيات الحية** تأتي من `ClientDataProvider` الحقيقي
  الذي يوفّره الـ adapter لاحقاً. في وضع الـ overlay يتولى
  `HookedDataProvider` القيم المتاحة من الخطافات فقط (CPS/Keystrokes/
  Session/Server من اللوج) ويبقي الباقي «—» بصدق، والافتراضي
  `NullDataProvider` يخلي كل عنصر HUD يعرض «—» بدل اختلاق أرقام.
- نفس الشيء لالتقاط Screenshot (عقد `CaptureSink` عبر الـ adapter) ومحتوى
  Minimap (عقد `MinimapAdapter` — العنصر يرسم إطاراً ونمطاً وهمياً مكتوباً عليه
  `adapter pending` حتى يوفر الـ adapter المحتوى).

لا يدّعي هذا المشروع العكس بأي شكل.

---

## البناء والتحقق

```powershell
# من جذر onyx-launcher:
powershell -ExecutionPolicy Bypass -File scripts\verify-client.ps1
```

السيناريو:
1. يرجّع `onyx-api` بـ javac إلى `client\deps\api-classes` (نفس أسلوب `build-loader.ps1`)
   لعدم وجود `api\build\classes` جاهزة.
2. يترجم كل مصادر العميل بـ `javac -encoding UTF-8` ضد كلاس-بات الـ API الحقيقي:
   `loader\build\selftest\classes;client\deps\api-classes` (عبر `@argfile` بسبب
   فراغات المسارات).
3. يشغّل `net.onyx.client.selftest.OnyxClientSelfTest` — كل الفحوص يجب أن تكون PASS
   (خروج غير صفر عند أي فشل).
4. يحزم `client\build\libs\onyx-client-1.0.0.jar` مع `onyx.mod.json` في جذر الـ jar
   ويتحقق من وجود نقطة الدخول.

أيضاً يوجد `build.gradle` (اختياري، مثل sample-mod): jar يضم مصادر العميل فقط،
والاعتماديات `compileOnly files(...)` على `onyx-loader-api` و `onyx-api`.

---

## البنية

```
client/
├── onyx.mod.json                 (id: onyx_client, environment: client, main+client → OnyxClientMod)
├── build.gradle
├── deps/api-classes/             (onyx-api المرجّع محلياً)
└── src/main/java/net/onyx/client/
    ├── OnyxClientMod.java        (OnyxModInitializer — تسجيل، أحداث، أمر /onyxclient)
    ├── render/                   RenderContext, RecordingRenderContext, VanillaRenderAdapter, FontSpec
    ├── module/                   Module, ModuleManager (سياسة منع الغش), ModuleCategory, ModuleToggledEvent
    │   ├── setting/              Bool/Slider/Color/Mode Setting
    │   └── builtin/              Freelook, Zoom, CleanMemory, ServerRulesGuard, ScreenshotTool, ClientDebug
    ├── hud/                      HudElement, HudManager, HudRenderEnv, ClientDataProvider, NullDataProvider
    │   └── element/              18 عنصر HUD (Fps, Cps, Ping, Coordinates, Keystrokes, ArmorStatus,
    │                             PotionEffects, Direction, Memory, Cpu, Gpu, SessionInfo, ServerInfo,
    │                             Waypoints, Minimap, CustomCrosshair, Hotbar, PerformanceMonitor)
    ├── editor/                   HudEditor (سحب/تحجيم/لون/خط/إخفاء/إعادة ضبط), HudProfileStore (hud-profiles.json)
    ├── gui/                      ClickGui (لوحات + بحث + إعدادات + keybinds), KeybindManager
    ├── theme/                    ClientTheme — 6 ثيمات + انتقالات
    ├── notify/                   NotificationManager (أولوية + مدة)
    ├── capture/                  ScreenshotManager (تسمية بتاريخ داخل مجلد الـ instance)
    ├── perf/                     PerformanceGuard (إخفاء اللعبة، Scale تلقائي، Budget لكل إطار)
    ├── tracking/                 CpsTracker (OnKeyPress الحقيقية), KeystrokeTracker
    ├── config/                   ClientConfig (client-config.json)
    ├── event/                    SimpleEventBus (مستقل للاختبارات؛ تحت المحمّل يُستخدم باس الـ loader)
    │                             + MouseClick (حدث النقر الحقيقي من الخطاف)
    ├── runtime/                  ClientRuntime (يربط كل شيء)
    ├── overlay/                  Cross-version overlay (OverlayWindow/GameWindowTracker/
    │                             AwtRenderContext/HookedDataProvider/OverlayRuntime/
    │                             OverlayConfig/OverlaySmokeTest/Win32-JNA)
    ├── input/                    GlobalInputHook/KeyHook/MouseHook (WH_*_LL) +
    │                             HookedMouseInput + MouseInput/SimulatedMouse
    └── selftest/                 OnyxClientSelfTest (main)
```

## نظام الوحدات — سياسة منع الغش

`ModuleManager.register` يرفض أي وحدة معرفها/اسمها يطابق كلمات محظورة
(esp, killaura, aimbot, xray, wallhack, reach, triggerbot, speedhack, nofall, …)
أي فئة خارج القائمة المسموحة (Render/HUD/Performance/Utility/Client)، برسالة
واضحة: *"ONYX client policy: … rejected … no ESP/killaura-style features in the
official client"*. `ServerRulesGuard` يعرض تحذيراً صادقاً عند تفعيل ميزة قد تخالف
قواعد بعض الخوادم (مثل Freelook): *"… may be disallowed on some servers. Check
the server's rules (/rules)…"*.

## ملفات التخزين (داخل مجلد config الخاص بالمود)

- `client-config.json` — الثيم، مفتاح فتح Click GUI (افتراضي 344 = RShift)،
  Keybinds، حالة الوحدات وإعداداتها، Scale اليدوي، Budget، البروفايل النشط.
- `hud-profiles.json` — بروفايلات HUD متعددة + استيراد/تصدير JSON.
- لقطات الشاشة: `<instance>/screenshots/screenshot_yyyy-MM-dd_HH-mm-ss-SSS.png`.

## Cross-version overlay — الرسم فوق نافذة اللعبة (جديد)

**يعمل على كل إصدارات Minecraft بدون أي تعديل داخل محرك اللعبة** — لا hook
داخل MC، ولا mixin، ولا نسخ لكل إصدار. الفكرة: نافذة AWT شفافة دائمة
الأسبقية تُرسم فوق نافذة اللعبة مباشرة + خطافات إدخال عامة (global hooks)
عبر JNA.

```powershell
# من جذر onyx-launcher:
powershell -ExecutionPolicy Bypass -File scripts\verify-client.ps1 -Smoke
```

- **النافذة**: `net.onyx.client.overlay.OverlayWindow` — إطار AWT بلا زخرفة،
  `always-on-top`، عنوان `ONYX Overlay`. كل إطار يُرسم في صورة ARGB خاصة
  بالنافذة عبر `Graphics2D` ويُنشر بـ **`UpdateLayeredWindow`** — نفس آلية
  الـ overlays الأصلية على Windows (شفافية لكل بكسل حقيقية). ملاحظة صادقة:
  جرّبنا `java.awt.BufferStrategy.show()` على نافذة layered و**لا يُنشر
  المحتوى على الشاشة** (paint يعمل والمحتوى لا يصل) — لذلك تمتلك النافذة
  سطحها الخاص (double-buffered) بدل الاعتماد على أنبوب الرسم في AWT، وهو
  نفس نموذج الـ BufferStrategy لكن النشر عبر Win32.
- **تخطي النقرات (click-through حقيقي)**: عبر JNA على HWND النافذة:
  `SetWindowLongW(GWL_EXSTYLE) |= WS_EX_LAYERED | WS_EX_TRANSPARENT |
  WS_EX_NOACTIVATE`. عند فتح ClickGUI يُزال `WS_EX_TRANSPARENT` فتصبح
  النافذة تفاعلية (النقر على مساحات شفافة تماماً يمر للأسفل حسب alpha)،
  وعند إغلاقها (RShift مرة ثانية) يعيد click-through فوراً.
- **تتبع نافذة اللعبة**: `GameWindowTracker` عبر `EnumWindows` +
  `GetWindowThreadProcessId` مطابقةً PID الـ JVM، مع polling كل ~250ms في
  خيط daemon باسم `onyx-overlay-tracker`، وكشف تغيّر الموضع/الحجم/الإخفاء
  (`IsWindowVisible`, `IsIconic`) — وكذلك يحدّث خاصية `onyx.gameHidden`
  التي يقرؤها `PerformanceGuard` أصلاً (إخفاء اللعبة = إيقاف الرسم
  وpark بدل حرق CPU).
- **خطافات الإدخال العامة**: `GlobalInputHook` + `KeyHook` (WH_KEYBOARD_LL)
  + `MouseHook` (WH_MOUSE_LL) عبر JNA مع MessageLoop في خيطي daemon
  (`onyx-overlay-keyhook` / `onyx-overlay-mousehook`). الخطافات
  **راقِبة فقط**: كل حدث يُمرر دائماً عبر `CallNextHookEx` (لا ابتلاع
  مدخلات إطلاقاً). المفاتيح تُحوَّل من VK إلى **GLFW codes** (نفس لغة
  الإعدادات والـ keybinds) — انظر `KeyHook.mapVkToGlfw`. المفاتيح تُتجاهل
  عندما تكون النافذة هدفها الـ overlay نفسه.
- **AwtRenderContext**: تنفيذ حقيقي كامل لـ `RenderContext` فوق
  `Graphics2D` (fill/outline/gradient/drawText/textWidth/clip/opacity) —
  عناصر HUD الـ 18 والـ ClickGUI والإشعارات والثيمات النشطة كلها تعمل
  **بدون أي تعديل** عليها. مساحة الرسم 1:1 مع مساحة العميل لنافذة اللعبة
  (بكسلات فعلية، DPI-aware عبر `deviceScale`).

### ما يعمل فعلاً من البيانات الحية

| القيمة | المصدر | الحالة |
|---|---|---|
| CPS (يسار/يمين) | `MouseHook` — نقرات حقيقية خلال آخر ثانية | ✅ حقيقية |
| Keystrokes (WASD/LMB/RMB) | `KeyHook` + `MouseClick` — مفاتيح حقيقية | ✅ حقيقية |
| Session/Uptime | وجود نافذة اللعبة المتتبعة (`onGameStart`/`onGameStop`) | ✅ حقيقية |
| Server address | آخر `Connecting to …` في `<onyx.instanceLogsDir>/logs/onyx-game.log` | ✅ من اللوج |
| FPS / Ping / الإحداثيات / الاتجاه / Armor / Effects / Hotbar / GPU / CPU/Mem | — | ❌ «—» بصدق (تبقى من الـ adapter) |
| Minimap / Hotbar sprites | — | ❌ إطارات `adapter pending` كما هي |

مزوّد البيانات في وضع الـ overlay هو `HookedDataProvider` — يلف
`NullDataProvider` ولا يخترع أي قيمة (FPS يظهر «—» لا رقم مختلق).
ServerInfo يقرأ اللوج فقط عند تمرير خاصية `onyx.instanceLogsDir`
(سيوصلها الإقلاع لاحقاً؛ افتراضياً «—»).

### خصائص التحكم

- `onyx.overlay.enabled` (افتراضي true) — مفتاح إيقاف صريح؛ الـ overlay
  يبدأ فقط داخل عملية لعبة حقيقية: `onyx.gameMainClass` موجود (يضعه
  الإقلاع) و`onyx.overlay.selftest` غير موجود (وضع الاختبار الذاتي
  يمنعه دائماً).
- `onyx.overlay.scale` (افتراضي 1.0، مدى 0.5..3.0) — مضاعف حجم عناصر HUD
  فوق قاعدة الـ guard (يُطبق في `PerformanceGuard.hudScaleMultiplier`).
- `onyx.instanceLogsDir` — مجلد الـ instance لقراءة `logs/onyx-game.log`.
- **Native Liberty**: إن غابت جرتات JNA (`client\libs\jna-*.jar` عن
  classpath اللعبة) يسجل العميل تحذيراً واضحاً
  *"overlay disabled: JNA missing"* ويستمر بلا رسم — السجل/الإعدادات/
  الوحدات/الأحداث كلها تعمل. نفس السلوك على أي منصة غير Windows.
  ملاحظة: على JDK الحديث قد يظهر تحذير `--enable-native-access` — JNA
  يعمل، ويُنصح الإقلاع بإضافة `--enable-native-access=ALL-UNNAMED`
  كي لا يُحظر الوصول الأصلي مستقبلاً.

### أدوات التحقق

- `OverlaySmokeTest` (`java net.onyx.client.overlay.OverlaySmokeTest` أو
  `verify-client.ps1 -Smoke`): يفتح overlay فوق نافذة Notepad إن وُجدت أو
  فوق إطار تجريبي داخلي، يرسم HUD كاملاً ~8 ثوانٍ، يطبع rect النافذة وحالة
  click-through وعدد الإطارات المنشورة، ويتحقق من بكسلات مرسومة فعلياً
  (`BitBlt` + `CAPTUREBLT`) ثم يقفل نظيفاً ويفك الخطافات.
- `OnyxClientSelfTest`: مجموعات جديدة — OverlayConfig (scale/rect/مواضع
  العناصر)، تحويل VK→GLFW، HookedDataProvider (CPS من طوابع زمنية
  محاكاة/keystrokes/session/قراءة اللوج)، تدفق `MouseClick` حتى
  `CpsHud` عبر EventBus، `AwtRenderContext` headless (رسم حقيقي على
  BufferedImage + بكسلات متغيرة + textWidth>0)، ومنع تشغيل الـ overlay
  في وضع الاختبار الذاتي + مسار "لا JNA" بلا انهيار.

### حدود صادقة معلنة

- **Exclusive fullscreen** قد يخفي الـ overlay — يُنصح بوضع
  windowed/borderless.
- خطافات LL هي **عالمية**: أثناء تشغيل الـ overlay تُرصد ضغطات النظام كلها
  (بدون ابتلاعها)؛ CPS يظهر حقيقياً أثناء اللعب وفي أي تطبيق أمامي.
- الكتابة في حقل بحث الـ ClickGUI عبر لوحة المفاتيح غير مدعومة بعد (واجهة
  `ClickGui` الحالية لا تعالج الأحرف) — البحث يُضبط برمجياً كما هو.
- بيانات FPS/Ping/إحداثيات لا تزال تتطلب طبقة game-adapter كما هي موثقة
  أدناه — الـ overlay لا يخترعها.

## ماذا ينقص للرسم الحقيقي؟ (الخطوة الموثقة التالية)

1. طبقة game-adapter داخل محرك اللعبة تنفّذ `VanillaRenderAdapter.GameRendererBinding`
   وتستدعي `bind(...)` — عندها `OnyxClientMod` يمرر سياق الرسم الحقيقي لـ `renderFrame`.
2. نفس الطبقة تربط `ClientDataProvider` الحقيقي (FPS/Ping/إحداثيات/…) و
   `ScreenshotManager.CaptureSink` و `MinimapHud.MinimapAdapter`.
3. أحداث الإفلات (key-release) غير موجودة في الـ API بعد — `KeystrokeTracker`
   يستخدم نافذة 150ms موثقة حتى تضاف.

---

## ملاحظة معمارية صادقة: التحميل عبر الـ loader

حمّل الـ loader حظرًا متعمدًا لـ `net.onyx.*` داخل classloader المودات
(`ModClassLoader.PARENT_ONLY_PREFIXES`): أي jar في `mods/` يحاول تحميل كلاسات من
`net.onyx.client` سيُرفض برسالة *"reserved package and can only be loaded from
the parent loader"* — هذا قصد، لحماية هوية `net.onyx.loader.api` + `net.onyx.api`
(هوية واحدة). بما أن حزمة هذا العميل هي `net.onyx.client` بحكم تعريفه كعميل رسمي،
فإن **العميل الرسمي يعمل من كلاس-بات المنصة (بجانب الـ loader نفسه)**، وجرة
`onyx-client-1.0.0.jar` توفر الميتاداتا وتشارك في الاكتشاف والتحقق. مثيل مثبت
عملياً عبر `net.onyx.loader.OnyxLoaderBootstrap` (الجرة في `mods/` + كلاسات
العميل على كلاس-بات الأب): الـ pipeline يقبل الميتاداتا، يبني نقاط الدخول،
`OnyxClientMod.onInitialize` يعمل مع باس الـ loader الحقيقي، يستقبل
`OnGameStart/OnGameStop` ويكتب `client-config.json` + `hud-profiles.json`
في مجلد config الخاص به. أي محاولة لتحميل نسخة *مسقطة* من هذا الجار بدون
كلاس-بات الأب سترفض من الـ loader بقاعدة الحجز — وهذا سلوك صحيح من المحمّل،
موثق هنا بلا تجميل.
