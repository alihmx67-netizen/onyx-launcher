# ONYX Launcher — UI

واجهة مشغّل **ONYX** مبنية بـ Vite + React 18 + TypeScript، مصممة للعمل داخل **Tauri 2**
(`frontendDist: ui/dist` و `devUrl: http://localhost:5173`).

## التشغيل

```powershell
cd ui
npm install
npm run dev        # خادم التطوير على المنفذ 5173 (devUrl الخاص بـ Tauri)
npm run build      # فحص TypeScript + بناء إنتاج في dist/
npm test           # اختبار i18n (تطابق مفاتيح ar/en)
```

## ملاحظات

- **24 صفحة** تُحمَّل كلها عبر `React.lazy` (Home, Play, Versions, Instances, Loaders, Mods,
  Modrinth, Modpacks, Resource Packs, Shaders, Skins, Capes, Multiplayer, Servers, Marketplace,
  Mod Creator, Academy, Performance, Java, Diagnostics, Account, Settings, About, Downloads).
- **i18n كامل**: `src/i18n/ar.ts` + `src/i18n/en.ts` — عربي RTL افتراضياً وإنجليزي LTR،
  مع فحص تطابق المفاتيح في `npm test`.
- **الثيم**: داكن افتراضياً + فاتح اختياري عبر `data-theme` على `<html>`.
- **الحركات**: تُعطَّل عبر إعداد "Disable animations" و/أو `prefers-reduced-motion`.
- كل أوامر Tauri تُستدعى بأسمائها الحرفية من العقد (`app_info`, `versions_list`,
  `launch_instance`, `game-event`, …) عبر `src/lib/api.ts`.
- عند التشغيل داخل متصفح بدون Tauri تظهر شريط معاينة وتُعرض أخطاء الأوامر بلطف
  مع أزرار إعادة المحاولة — لا أزرار وهمية.
