# ONYX Modding API (`net.onyx.api`)

واجهة المودات الرسمية لمنصة ONYX. تعتمد فقط على `onyx-loader-api` (عبر jar من مسار نسبي،
Build order في الأسفل). بدون أي اعتماديات خارجية.

*The official mod-facing API of the ONYX platform. Depends only on `onyx-loader-api`; no external dependencies.*

## الحزم / Packages

| Package | Content |
|---|---|
| `net.onyx.api` | `OnyxApi` — static access point: `getEventBus()`, `getRegistry()`, `getCommands()`, `getEnvironment()`, `getMod(id)`, `getConfig(modId)` |
| `net.onyx.api.event` | 20 events (كل حدث يمتد `Event<T>` مع payload، بعضها `Cancellable`): OnGameStart, OnGameStop, OnPlayerJoin, OnPlayerLeave, OnWorldLoad, OnWorldSave, OnPlayerTick, OnClientTick, OnServerTick, OnBlockBreak, OnBlockPlace, OnItemUse, OnEntitySpawn, OnEntityDeath, OnKeyPress, OnChatMessage + `CancellableChatMessage`, OnScreenOpen, OnRender, OnResourceReload, OnCommandRegistration + `EventBus` (subinterface of the loader bus) |
| `net.onyx.api.registry` | `OnyxRegistry` (registerItem/registerBlock/registerEntity + `RegistryListener`) |
| `net.onyx.api.command` | `CommandRegistry.register(name, executor)` + `CommandExecutor` |
| `net.onyx.api.config` | `ModConfig` interface (JSON per mod at `config/<modid>.json`; implementation `JsonModConfig` lives in loader-impl) |
| `net.onyx.api.network` | **Scaffold contracts only**: `ChannelId`, `PacketListener` |

## جدول الحالة الصادق / Honest status table

| يعمل الآن (مُختبَر في selftest) | يحتاج layer لاحقاً |
|---|---|
| `OnyxApi` wiring — يثبّتها المحمّل قبل تشغيل أي entrypoint | **Game adapter**: إطلاق الأحداث من داخل محرك اللعبة الحقيقي (ticks/players/blocks/entities). الأحداث اليوم تُطلق فقط من مستوى المحمّل (OnGameStart قبل تسليم التحكم للعبة، OnGameStop عند الإيقاف) |
| EventBus كامل: أولويات، Cancellable، عزل أخطاء، إحصاءات | تسليم `RegistryListener` إلى ريجستري اللعبة الحقيقي (الخريطة قابلة للتوسع والاستماع تعمل الآن) |
| Registry/Commands/Config كاملة كمتجر بيانات + تنفيذ أوامر من المحمّل | ربط الأوامر بوحدة التحكم داخل اللعبة |
| عقود Networking موثّقة | أي transport فعلي للشبكة |

## Build order (Gradle)

```powershell
# 1) build the loader-api jar first
cd ..\loader
gradle :onyx-loader-api:build
# 2) then this module (consumes ../loader/onyx-loader-api/build/libs/onyx-loader-api-1.0.0.jar)
gradle build
```

`scripts/build-loader.ps1` (plain JDK) produces the same jars without Gradle —
the javac/java path is the primary verification in this environment.
Toolchain targets Java 17 by default (`-PonyxJavaVersion=25` to override).

## مثال مود / Example mod

انظر `../sample-mods/onyx-first-mod` — يُبنى عبر `..\scripts\build-sample-mod.ps1`.
