# مدرسه (madrese)

سامانهٔ آموزش آنلاین فارسی (RTL) روی **Cloudflare Workers + D1 + Durable Objects**، برای مدرسه‌ای با ۳۶۰ دانش‌آموز، ۴ کلاس در هر پایه (۷ تا ۹) و ۱۲ کلاس هم‌زمان از ۰۸:۰۰ تا ۱۳:۰۰ به وقت تهران.

> وضعیت: **فاز ۱ کامل و تست‌شده** (حساب‌ها، نقش‌ها، پنل مدیر کل و مدیر مدرسه، امنیت). فازهای ۲ تا ۵ در `../PROGRESS.md` فهرست شده‌اند.

## چرا این معماری

| نیاز | تصمیم | دلیل |
|---|---|---|
| بدون CDN و فونت اینترنتی | فونت وزیرمتن از `@fontsource/vazirmatn` داخل بسته | اینترنت ضعیف ایران؛ هیچ درخواست خارجی وجود ندارد |
| Worker + دارایی استاتیک | یک Worker با `assets` binding (نه Pages) | دارایی‌های استاتیک در پلن رایگان نامحدود و بدون مصرف CPU |
| پایگاه‌دادهٔ اصلی | D1 | سهمیهٔ رایگان: ۵ میلیون سطر خوانده و ۱۰۰ هزار سطر نوشته در روز |
| هر مدرسه یک Durable Object | کلاس `SchoolDO` | کلاس زندهٔ همان مدرسه، Rate limit و (در فاز ۳) فایل‌های تکه‌ای |
| رمزنگاری رمز عبور | PBKDF2-SHA256 با ۱۰۰٬۰۰۰ دور **داخل Durable Object** | سقف CPU درخواست Worker رایگان ۱۰ms است و PBKDF2 حدود ۲۰ms می‌برد؛ DO تا ۳۰ ثانیه اجازه دارد |
| فایل‌ها (فاز ۳) | تکه‌های ~۱ مگابایتی در SQLite همان DO | R2 کارت بانکی می‌خواهد؛ سقف ۱ گیگابایت برای هر DO در پلن رایگان کافی است |

## اجرای محلی

```bash
cd madrese
npm ci
cp .dev.vars.example .dev.vars      # SETUP_CODE را با یک رشتهٔ تصادفی ≥۱۶ نویسه عوض کنید
npm run build
npm run dev                        # http://localhost:8790
```

`npm run dev` از Wrangler در حالت محلی استفاده می‌کند: D1 و Durable Object شبیه‌سازی‌شده، بدون نیاز به حساب Cloudflare و بدون هیچ درخواست بیرونی.

سپس:

1. `/setup` را باز کنید، کد `SETUP_CODE` و مشخصات خودتان را وارد کنید → حساب **مدیر کل** ساخته می‌شود.
2. در پنل، «مدرسه‌ها» → ساخت مدرسه؛ «مدیر مدرسه» → ساخت حساب مدیر و گرفتن **کد فعال‌سازی**.
3. با کد فعال‌سازی در `/activate` رمز بسازید و وارد شوید.
4. با حساب مدیر مدرسه، معلم اضافه کنید و کد فعال‌سازی معلم را حضوری بدهید.

## تست

```bash
npm test
```

۳۵ تست روی Wrangler محلی و D1/DO واقعی اجرا می‌شود؛ از جمله: کد راه‌اندازی اشتباه، ورود نامعتبر، CSRF، Origin بیگانه، محدودیت نرخ، دسترسی متقاطع بین دو مدرسه، بستن نشست‌ها پس از تغییر رمز، تعلیق کاربر، هدرهای امنیتی، نبود منابع خارجی در صفحه‌ها.

## استقرار

### راه اول: GitHub Actions (پیشنهادی)

`.github/workflows/madrese-deploy.yml` با push روی `Main` (فقط وقتی `madrese/**` تغییر کند) یا به‌صورت دستی اجرا می‌شود و این کارها را انجام می‌دهد:

1. تست کامل روی runner
2. ساخت پایگاه‌دادهٔ `madrese-db` اگر وجود نداشته باشد
3. اعمال طرح پایگاه‌داده (`wrangler d1 execute --remote`)
4. انتشار Worker با نام `madrese` و Durable Object آن
5. بررسی `/api/health`

Secretهای لازم در GitHub: `CLOUDFLARE_API_TOKEN` (دسترسی Workers Scripts: Edit، D1: Edit) و `CLOUDFLARE_ACCOUNT_ID`. اختیاری: `MADRESE_SETUP_CODE`.

### راه دوم: از روی دستگاه خودتان

```bash
cd madrese
export CLOUDFLARE_ACCOUNT_ID=...   # هرگز در فایل مخزن نگذارید
export CLOUDFLARE_API_TOKEN=...    # Secret
node scripts/deploy.mjs
npx wrangler secret put SETUP_CODE # با --config wrangler.deploy.jsonc
```

اسکریپت فقط منابعِ با نام `madrese` را می‌سازد/به‌روز می‌کند و توکن را چاپ نمی‌کند.

### دامنهٔ اختصاصی

در `wrangler.jsonc` بخش زیر را (با دامنهٔ خودتان) از حالت توضیح خارج کنید و دوباره استقرار بدهید:

```jsonc
"routes": [{ "pattern": "madrese.example.ir", "custom_domain": true }]
```

## ساختار

```
madrese/
├── wrangler.jsonc          پیکربندی Worker، D1، Durable Object، دارایی‌ها
├── src/
│   ├── index.js            ورودی Worker
│   ├── api.js              روتر API + نشست + CSRF + خطاها
│   ├── schema.js           طرح D1 (idempotent)
│   ├── router.js           روتر کوچک
│   ├── lib/                crypto، http، auth، validate، users، audit
│   ├── routes/             setup، auth، admin، manager
│   ├── do/school.js        SchoolDO (هش رمز، محدودیت نرخ، آمادهٔ فایل و کلاس زنده)
│   └── client/             CSS/JS/آیکون/سرویس‌ورکر (با esbuild بسته‌بندی می‌شود)
├── public/                 صفحه‌های HTML، مانیفست، _headers
├── scripts/deploy.mjs      استقرار بی‌خطر
└── tests/                  تست‌های end-to-end روی Wrangler محلی
```

## امنیت

- رمزها با PBKDF2-SHA256 (نمک تصادفی ۱۶ بایتی، ۱۰۰٬۰۰۰ دور) هش می‌شوند؛ خود رمز هیچ‌جا ذخیره نمی‌شود.
- نشست: کوکی `HttpOnly` + `SameSite=Lax` + `Secure` روی HTTPS؛ در پایگاه‌داده فقط هش توکن ذخیره می‌شود.
- هر درخواست تغییردهنده: بررسی `Origin` + توکن CSRF دوگانه.
- دسترسی‌ها روی سرور در هر درخواست بررسی می‌شود (نه در کلاینت)؛ مدیر مدرسه فقط دادهٔ مدرسهٔ خودش را می‌بیند.
- کدهای فعال‌سازی یک‌بارمصرف با انقضا و فقط به‌صورت هش در پایگاه‌داده.
- محدودیت نرخ در SQLite همان DO (اتمی، بدون سرویس بیرونی).
- لاگ رویدادها (`audit_log`) بدون دادهٔ حساس.
- هدرهای امنیتی و CSP سخت‌گیرانه در `public/_headers`؛ هیچ اجرای HTML/SVG آپلودی در برنامه نیست.
