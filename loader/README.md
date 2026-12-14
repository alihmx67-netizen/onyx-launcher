# ONYX Native Loader

محمّل مودات **جديد كلياً** (standalone) — ليس Fabric وليس واجهة فوقه، ولا يحتوي أي كود منسوخ من Fabric/Forge.
هو من يقوم بالإقلاع (`OnyxLoaderBootstrap.main`)، يشغّل خط أنابيب تحميل المودات كاملاً، ثم يستدعي كلاس اللعبة
داخل `ParentLastClassLoader` خاص به.

*A completely new, standalone mod loader (not Fabric, not a wrapper). It boots first, runs the full mod
loading pipeline, then hands control to the game inside its own classloading architecture.*

## التحقق السريع / Quick verification

```powershell
.\scripts\verify-loader.ps1     # javac compile + full selftest (133 checks) — primary path
.\scripts\build-sample-mod.ps1  # builds the sample mod jar with plain javac/jar
```

Gradle (official build, optional):

```powershell
# order matters (cross-root jar dependencies):
cd loader ; gradle :onyx-loader-api:build
cd ..\api ; gradle build
cd ..\loader ; gradle build
# Gradle not guaranteed in this environment; javac/java is the primary path.
# Toolchain targets Java 17; with only JDK 25 installed run: gradle -PonyxJavaVersion=25 build
```

## الوحدات / Modules

| Module | Content | Deps |
|---|---|---|
| `onyx-loader-api` | `net.onyx.loader.api` — OnyxMod, OnyxModInitializer, OnyxLogger, EventBus, Event, Cancellable, Priority, ModEnvironment, ConfigDir | none |
| `onyx-loader-impl` | `net.onyx.loader` + subsystems + `net.onyx.loader.selftest` | onyx-loader-api, onyx-api, ASM 9.7 (optional) |
| `api/onyx-api` | `net.onyx.api` — OnyxApi, events, registry, commands, config, networking contracts | onyx-loader-api (jar) |

## الأنظمة الخمسة والعشرون / The 25 systems (all implemented)

| # | System | Status | Notes |
|---|---|---|---|
| 1 | ModDiscoverySystem | ✅ works | jar-only scan + JSON cache `.onyx-cache/mods-cache.json` (key: path+size+mtime) |
| 2 | ModLoadingPipeline | ✅ works | Discover→Parse→Validate→Resolve→Sort→LoadClasses→Instantiate→Lifecycle, timed + logged |
| 3 | ModMetadataFormat + Validator | ✅ works | strict; errors + warnings lists; entrypoint classes checked against jar entries |
| 4 | EntrypointSystem | ✅ works | main/client/server/prelaunch via reflection, per-mod isolation |
| 5 | DependencyResolver | ✅ works | required/optional/incompatible, Kahn topological sort, cycle DFS + clear report |
| 6 | ClassLoadingArchitecture | ✅ works | per-mod `URLClassLoader`, **parent-last**, reserved packages (`net.minecraft.*`, `com.mojang.*`, `net.onyx.*`, JDK) parent-only, package owner registry |
| 7 | ModLifecycleManager | ✅ works | CONSTRUCT→…→STOPPED with `LoadedState`, failure blocks only that mod + its dependents |
| 8 | ModInitializationManager | ✅ works | dependency-ordered init; optional parallel levels (`onyx.init.parallel=true`) |
| 9 | ModEnvironmentDetector | ✅ works | `--onyx-env` arg > `onyx.environment` property > default client |
| 10 | SideDetection | ✅ works | client-only/server-only filtering with report |
| 11 | VersionCompatibilityManager | ✅ works | `minecraft_versions` + `loader_version` checks with drop reasons |
| 12 | ClassTransformationFramework | ✅ works | chain per mod from `transformations`; ASM 9.7 present in `loader/libs/` (see note) |
| 13 | EventBusSystem | ✅ works | priority dispatch, Cancellable short-circuit, listener isolation, unsubscribe, stats |
| 14 | ModRegistrySystem | ✅ works | id→ModContainer, read/write lock, counters |
| 15 | NestedJarDependencySupport | ✅ works | `META-INF/jars/*.jar` → `.onyx-cache/jij/`, SHA-256 dedupe, version conflicts reported |
| 16 | AccessTransformationSystem | ✅ works (ASM) | `AsmAccessTransformer` via asm-tree; publicize + final removal (see ASM note) |
| 17 | MappingResolutionSystem | ✅/⏳ | Tiny v2 subset reader + registry work; **full game-mapping integration is a later phase** |
| 18 | ModConflictDetection | ✅ works | duplicate ids, package overlap, declared incompatibles → ConflictReport |
| 19 | CrashIsolationAndReporting | ✅ works | per-mod try/catch, crash reports in `.onyx-cache/crash-reports/`, pipeline continues |
| 20 | RuntimeCompatibilityValidation | ✅ works | `java_versions` range vs running JVM + runtime info |
| 21 | LoaderApiVersionManagement | ✅ works | `OnyxLoaderVersion.API_VERSION = "1.0.0"` checked against `loader_version` |
| 22 | SecureModFileVerification | ✅ works | optional `mods/.onyx-manifest.json` SHA-256 allowlist; explicit UNTRUSTED warning otherwise |
| 23 | ModLoadingPerformanceOptimizer | ✅ works | parallel scan, metadata cache, single-pass jar reading, stage timings |
| 24 | DiagnosticsReport | ✅ works | `diagnostics-report.json/.txt` in `.onyx-cache/` |
| 25 | DeveloperMode | ✅ works | `-Donyx.devmode=true`: verbose, no cache, fresh scan, printed timings |

### ملاحظة صادقة عن ASM / Honest ASM note

ASM **9.7** تم تنزيله فعلياً إلى `loader/libs/` (asm, asm-tree, asm-commons) والـ `AsmAccessTransformer`
يعمل فعلياً (تم إثباته في الاختبار الذاتي على class files بصيغة `--release 21`).
لكن: ASM 9.7 يدعم class files حتى Java 23 (v67) فقط — ملفات Java 25 (v69) تُرفض بأمان
(سجل خطأ واضح + البقاء على البايت-كود الأصلي). حلّان: ترجمة المودات بـ `--release 21`،
أو استبدال مكتبات ASM بأحدث إصدار لاحقاً. لا يتم كتابة أي bytecode يدوياً — كل التعديل عبر
`ClassReader → ClassNode → ClassWriter`.

*ASM 9.7 is downloaded to `loader/libs/` and the access transformer is proven working in the selftest
(on `--release 21` class files). It cannot parse Java 25 (v69) class files — degrade path is safe and loud.*

## ما يعمل الآن / ما يحتاج طبقة لاحقة

| يعمل الآن (مُختبَر) | يحتاج layer لاحقاً |
|---|---|
| كل الأنظمة الـ 25 أعلاه على مستوى المحمّل | **Game adapter**: ربط أحداث `net.onyx.api.event` بمحرك اللعبة الحقيقي (ticks, players, blocks...) |
| الإقلاع وتسليم التحكم للعبة عبر `ParentLastClassLoader` | قراءة معلومات داخلية من اللعبة (المكالمات تعمل فقط عند توفّر classpath اللعبة) |
| EventBus/Registry/Commands/Config كاملة التشغيل | تنفيذ الـ Registry داخل ريجستري اللعبة (الربط عبر `RegistryListener`) |
| Jar-in-Jar، الكاش، التقارير، الأمان | **Mappings كاملة للعبة حقيقية** (تحميل/اختيار official→named و remap جرات اللعبة) |
| ASM access transformers | دعم class files الجديدة جداً (تحديث ASM) |
| Selftest: **133 PASS / 0 FAIL** | Networking transport (الحالي: عقود فقط `PacketListener`/`ChannelId`) |

## تشغيل المحمّل / Running

```powershell
java "-Donyx.modsDir=path\to\mods" `
     "-Donyx.gameMainClass=net.minecraft.client.main.Main" `
     "-Donyx.gameClasspath=game.jar;other.jar" `     # File.pathSeparator separated
     "-Donyx.gameArgsJson=[`"--version`",`"1.0.0`"]" `
     "-Donyx.environment=client" `
     "-Donyx.gameVersion=1.0.0" `
     -cp "loader\build\selftest\classes;loader\libs\*" `
     net.onyx.loader.OnyxLoaderBootstrap
```

خصائص النظام / System properties:

| Property | Default | Meaning |
|---|---|---|
| `onyx.modsDir` | `mods` | mods directory (jar only, top-level) |
| `onyx.gameMainClass` | – (loader-only mode) | game main class invoked after mods load |
| `onyx.gameClasspath` | – | game classpath, `;`-separated (File.pathSeparator) |
| `onyx.gameArgsJson` | `[]` | JSON array of game args |
| `onyx.environment` | `client` | `client`/`server` (or `--onyx-env` arg) |
| `onyx.gameVersion` | – | enables real `minecraft_versions` matching |
| `onyx.cacheDir` | `.onyx-cache` | cache/crash/diagnostics directory |
| `onyx.configDir` | `config` | per-mod JSON config root |
| `onyx.devmode` | `false` | verbose + no cache + fresh scan + timings |
| `onyx.init.parallel` | `false` | parallel init of independent mods |
| `onyx.debug` | `false` | OnyxLogger debug lines |

بدون `onyx.gameMainClass` يعمل المحمّل في **loader-only mode** (ينهي الخط أنابيب، يرسل OnGameStart/OnGameStop، ويخرج 0) —
هذه الطريقة مستخدمة لاختبار المودات بدون لعبة.

*Without `onyx.gameMainClass` the loader runs in loader-only mode — used to test mods without a game.*

## بنية المجلدات / Layout

```
onyx-launcher/
├── loader/                    # loader Gradle root
│   ├── onyx-loader-api/       # public API (net.onyx.loader.api)
│   ├── onyx-loader-impl/      # implementation (net.onyx.loader.*)
│   ├── libs/                  # ASM 9.7 jars (optional)
│   ├── docs/ONYX-MOD-FORMAT.md
│   └── README.md
├── api/onyx-api/              # modding API Gradle root (net.onyx.api)
├── sample-mods/onyx-first-mod/
└── scripts/                   # build-loader.ps1, verify-loader.ps1, build-sample-mod.ps1
```

صيغة المودات: `docs/ONYX-MOD-FORMAT.md` — وثيقة حقل-بحقل لـ `onyx.mod.json`.
