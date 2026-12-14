# Microsoft Authentication — تسجيل الدخول

ONYX يدعم تسجيل الدخول بحساب Microsoft **بدون أي تسجيل تطبيق**. المعرّف المستخدم هو معرّف تطبيق
لانشر Minecraft الرسمي `00000000402b5328`، مضمّن داخل التطبيق، ويُستخدم مع صفحة `login.live.com`
الرسمية. لا يوجد Client Secret داخل ONYX إطلاقاً.

## كيف يسجّل المستخدم الدخول

1. صفحة **الحساب** في ONYX → زر **تسجيل الدخول**.
2. يفتح المتصفح صفحة Microsoft الرسمية (login.live.com) بمعرّف اللانشر المدمج.
3. المستخدم يسجّل دخوله بحساب Microsoft الخاص به.
4. بعد التحويل، ينسخ شريط العنوان كاملاً (أو الكود) ويلصقه في خانة ONYX.
5. ONYX يبادل الكود بالـtokens ويجلب البروفايل (الاسم، UUID، السكن، الكاب) ويحفظ الـtokens في
   OS Keyring.

لا حاجة لـEntra ولا لـ`MICROSOFT_CLIENT_ID` ولا لأي إعداد إضافي — التطبيق يعمل مباشرة بعد التثبيت.

## ماذا يحدث تقنياً

```
Authorization Code + PKCE (S256)
→ login.live.com token (XboxLive.signin offline_access)
→ Xbox Live user token (d=<msa>)
→ XSTS authorize (rp://api.minecraftservices.com/)
→ api.minecraftservices.com/authentication/login_with_xbox
→ /minecraft/profile (id, name, skins, capes)
→ tokens في OS Keyring (لا أسرار في الملفات)
```

## حدود ووضوح

- حسابات الأطفال بدون Xbox تُرفض برسالة واضحة (كود XSTS 2148910233...).
- النطاق المستخدم `XboxLive.signin offline_access` فقط — لا صلاحيات إضافية.
- الـrefresh token لا يُكتب في `accounts.json`؛ يُخزَّن فقط في Windows Credential Manager
  (مقسّماً على عدة مدخلات بسبب حد 2560 بايت).
- طريقة Device Code القديمة أُزيلت من الواجهة؛ المعرّف الرسمي لا يعمل مع `login.microsoftonline.com`
  (AADSTS700016)، لذلك المسار الصحيح الوحيد هو `login.live.com` أعلاه.
