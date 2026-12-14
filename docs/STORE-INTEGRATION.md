# Store Integration — عقد تكامل متجر ONYX

طبقة المتجر (`onyx-store`) مبنية على **عقد واضح لا افتراضات**:

## الإعداد

```powershell
setx ONYX_STORE_BASE_URL "https://store.your-domain.com"
```

## العقد المتوقع من الباكند

| Endpoint | الطريقة | الاستجابة |
| --- | --- | --- |
| `GET /api/v1/products?page=N&category=X` | GET | `{items: StoreProduct[], total: number}` |
| `GET /api/v1/products/{id}` | GET | `StoreProduct` |

```jsonc
// StoreProduct
{
  "id": "anti-cheat-pro",
  "title": "AntiCheat Pro",
  "description": "...",
  "category": "plugins",       // plugins | mods | tools
  "price": 8.99,
  "currency": "USD",
  "author": "ONYX",
  "image_url": "https://...",
  "featured": true,
  "updated_at": "2026-01-01T00:00:00Z"
}
```

## القواعد الأمنية

- **لا مفاتيح دفع ولا أسرار في تطبيق سطح المكتب** — الشراء والدفع 2FA يجريان في الموقع نفسه؛ اللانشر يعرض الكتالوج فقط.
- الحالة الصادقة: عند غياب `ONYX_STORE_BASE_URL` تظهر شاشة إعداد وليس بيانات وهمية.
- الكاش: ملفات JSON مؤقتة في `cache/launcher/store/` (تنتهي تلقائياً).
