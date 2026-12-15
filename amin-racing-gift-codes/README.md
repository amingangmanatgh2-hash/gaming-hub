# AMIN RACING 3D – سرور کد هدیه (Gift-code server)

سرور آنلاین کدهای هدیهٔ بازی AMIN RACING 3D با **داشبورد مدیریت امن**.
Cloudflare Worker + پایگاه‌دادهٔ D1 (SQLite)، بدون هیچ وابستگی جانبی.

> ساخت مخزن جداگانهٔ `amin-racing-gift-codes` با توکن فعلی ممکن نبود (GitHub خطای 403 داد)، برای همین این پوشه
> داخل `gaming-hub` است. این پوشه کاملاً مستقل است: کافی است محتوای آن را در یک مخزن جدید کپی کنید
> (`git subtree split -P amin-racing-gift-codes -b gift-codes` و push به مخزن جدید) و فایل
> `.github/workflows/gift-codes.yml` را هم منتقل کنید (مسیر `working-directory` را به `.` تغییر دهید).

## امنیت (خلاصه)
- **لیست کدها هرگز داخل APK نیست.** بازی فقط کد واردشده را می‌فرستد و سرور تصمیم می‌گیرد چه جایزه‌ای بدهد.
- هر بازیکن یک شناسهٔ ناشناس + توکن مخفی ۲۵۶بیتی می‌گیرد (`/v1/register`)؛ فقط هش توکن ذخیره می‌شود، پس شناسهٔ کسی را نمی‌توان جعل کرد.
- ثبت استفاده **اتمیک** است (یک تراکنش D1): شرط‌های اعتبار، سقف استفاده و «یک بار برای هر بازیکن» داخل همان دستور INSERT بررسی می‌شوند؛ کلیدهای یکتا جلوی استفادهٔ دوباره در درخواست‌های هم‌زمان را می‌گیرند و شمارندهٔ استفاده از روی ردیف‌های ثبت‌شده محاسبه می‌شود.
- هدر `Idempotency-Key`: اگر اینترنت وسط کار قطع شود و بازی دوباره بفرستد، همان نتیجهٔ قبلی برمی‌گردد و جایزه دو بار داده نمی‌شود.
- محدودیت تلاش: حدس‌زدن پشت‌سرهم کدها (بازیکن و IP)، ثبت‌نام زیاد از یک IP و ورود مدیر (۵ تلاش در ۱۵ دقیقه).
- داشبورد: رمز فقط در Secret کلودفلر (`ADMIN_PASSWORD`)، کوکی نشست `HttpOnly; Secure; SameSite=Strict`، محافظت CSRF، CSP با nonce، `X-Frame-Options: DENY`، و **گزارش فعالیت (audit log)** برای همهٔ تغییرات.
- خروجی CSV در برابر «فرمول‌تزریقی» اکسل ایمن شده است.

## API بازیکن
| مسیر | توضیح |
|---|---|
| `POST /v1/register` | `{app, versionCode}` → `{playerId, token}` |
| `POST /v1/redeem` | هدرهای `Authorization: Bearer <playerId>.<token>` و `Idempotency-Key`، بدنه `{code}` |
| `GET /v1/history` | تاریخچهٔ استفادهٔ همین بازیکن |
| `GET /health` | سلامت سرویس |

خطاها (همه با `message_fa` و `message_en`): `INVALID`، `EXPIRED`، `NOT_STARTED`، `ALREADY_REDEEMED`، `DISABLED`،
`MAX_USES`، `NOT_ALLOWED`، `RATE_LIMITED`، `AUTH`، `BANNED`، `IDEMPOTENCY_CONFLICT`.

پاسخ موفق: `{ok, code, redemptionId, at, replayed, grants:[…]}`. انواع `grants`:
`money`، `money_unlimited`، `missions` (شناسهٔ مراحل)، `cars` (شناسهٔ ماشین‌ها؛ افسانه‌ای سطح N = شناسهٔ 13+N)،
`upgrade`، `upgrade_custom`، `everything_max`. انتخاب‌های تصادفی روی سرور انجام و همراه رکورد ذخیره می‌شوند.

## انواع جایزه (داشبورد)
- **پول**: مقدار ثابت/دلخواه/خیلی زیاد (تا ۲ میلیارد) یا «نامحدود» (بازی آن را با سقف امن و بدون سرریز اعمال می‌کند).
- **باز کردن**: یک مرحله، یک فصل یا همهٔ مراحل (فقط محتوای موجود: ۳ فصل × ۴ مرحله).
- **افسانه‌ای ۱ تا ۱۵**: سطح مشخص، تصادفی در بازه، چند سطح انتخابی، بالاترین، همه.
- **ماشین**: یکی، چندتا، همه، کل یک گروه، یا تصادفی از یک گروه (`street`، `muscle`، `offroad`، `performance`، `mythic`).
- **ارتقا**: بخش‌های `engine`، `acceleration`، `top_speed`، `handling`، `braking`، `suspension`، `tires`، `nitro` یا همه؛ سطح مشخص یا max؛ برای یک ماشین، ماشین انتخاب‌شده، ماشین‌های خریداری‌شده یا همه.
- **ارتقای سفارشی**: ماشین، بخش، از سطح/تا سطح، مقدار افزایش، دائمی یا موقت (چند ساعت)؛ چندتا در یک کد.
- **همه‌چیز حداکثر (EVERYTHING MAX)**.
- هر ترکیبی از موارد بالا (تا ۲۵ جایزه در یک کد).

تنظیمات هر کد: تاریخ ساخت، شروع و انقضا، حداکثر استفاده یا نامحدود، تعداد استفادهٔ فعلی، یک بار برای هر بازیکن،
محدود به یک بازیکن خاص، وضعیت فعال/غیرفعال، توضیح و کمپین. کدهای دستی بدون حساسیت به حروف بزرگ/کوچک و
خط‌تیره/فاصله ذخیره و تکراری‌ها رد می‌شوند. تولید گروهی امن ۱۰، ۱۰۰ یا ۵۰۰ کد با قالب `AR7K-X92P-MQ5L`
(بدون حروف گیج‌کنندهٔ 0/O/1/I/L)، خروجی CSV/TXT، فعال/غیرفعال/حذف گروهی.

## راه‌اندازی خودکار با GitHub Actions (پیشنهادی)
در تنظیمات مخزن ← Secrets and variables ← Actions این سه Secret را بسازید:

| نام | مقدار |
|---|---|
| `CF_API_TOKEN` | توکن API کلودفلر با دسترسی **Workers Scripts: Edit** و **D1: Edit** (Account) |
| `CF_ACCOUNT_ID` | شناسهٔ حساب کلودفلر |
| `GIFT_ADMIN_PASSWORD` | رمز داشبورد (حداقل ۱۲ کاراکتر، تصادفی) |

سپس آخرین اجرای workflow «AMIN RACING gift-code server» را دوباره اجرا کنید (Actions ← آن workflow ← آخرین اجرا ←
**Re-run all jobs**). دکمهٔ Run workflow فقط برای workflowهای شاخهٔ اصلی دیده می‌شود. هر تغییر در این پوشه هم آن را
خودکار اجرا می‌کند. این workflow:
تست‌ها را اجرا می‌کند، پایگاه‌داده را می‌سازد/پیدا می‌کند، migration ها را اعمال می‌کند، Worker را منتشر می‌کند،
رمز مدیر را تنظیم می‌کند، سرویس زنده را تست می‌کند و آدرس را در `amin-racing-3d/gift-api-url.txt` می‌نویسد
تا بیلد بعدی بازی به آن وصل شود. همچنین آدرس را در `services.giftApi` مانیفست زندهٔ آپدیت می‌گذارد تا
بازی‌هایی که قبلاً نصب شده‌اند هم بدون APK جدید به سرور وصل شوند. حساب کلودفلر باید یک زیردامنهٔ `workers.dev` داشته باشد (یک بار باز کردن بخش
Workers در داشبورد کلودفلر آن را می‌سازد).

## راه‌اندازی دستی
```bash
cd amin-racing-gift-codes
npm ci
npx wrangler login
npx wrangler d1 create amin-racing-gift-codes      # database_id را در wrangler.toml بگذارید
npx wrangler d1 migrations apply DB --remote
npx wrangler deploy
npx wrangler secret put ADMIN_PASSWORD
```
داشبورد: `https://amin-racing-gift-codes.<subdomain>.workers.dev/admin`

## اجرای محلی و تست
```bash
npm ci
echo 'ADMIN_PASSWORD="local-test-password-123"' > .dev.vars
npm run migrate:local
npm run dev                       # http://127.0.0.1:8787/admin
npm run test:unit
BASE=http://127.0.0.1:8787 ADMIN_PASSWORD=local-test-password-123 npm run test:api
```
`test/api.test.mjs` جریان کامل را تست می‌کند (۵۶ مورد): ورود مدیر، CSRF، ساخت/تکراری/اعتبارسنجی، همهٔ خطاهای
بازیکن، idempotency، رقابت هم‌زمان ۱۲ بازیکن روی ۵ ظرفیت، تولید گروهی، خروجی، عملیات گروهی، تاریخچه،
آمار، گزارش فعالیت و محدودیت حدس‌زدن. این تست دادهٔ آزمایشی می‌سازد؛ روی پایگاه‌دادهٔ اصلی اجرا نکنید.

> وضعیت: سکرت‌های `CF_API_TOKEN`، `CF_ACCOUNT_ID` و `GIFT_ADMIN_PASSWORD` اضافه شده‌اند؛ هر push روی این پوشه سرور را دوباره منتشر می‌کند.

## E-mail codes (account verification + forgot password) — free, works from Iran

The Worker sends mail itself over SMTP (`src/mail.js`, no SDK), using an ordinary Gmail account:

1. In the Google account that should send the codes, turn on **2-Step Verification**.
2. Open <https://myaccount.google.com/apppasswords>, create an app password (any name, e.g.
   "Amin Racing"). Google shows 16 letters like `abcd efgh ijkl mnop`.
3. Add two repository secrets (Settings → Secrets and variables → Actions → New repository secret):
   - `GMAIL_ADDRESS`: the Gmail address, e.g. `aminracing3d@gmail.com`
   - `GMAIL_APP_PASSWORD`: the 16 letters (spaces are fine)
4. Run the "AMIN RACING gift-code server (test + deploy)" workflow (Actions → Run workflow).
5. In the admin panel, open **⚙️ Game settings → 📧 E-mail → Send test e-mail**.

Gmail allows about 500 mails a day on a free account. Players receive the codes from that address.
Brevo (`BREVO_API_KEY` + `MAIL_FROM`) still works as an alternative; Gmail is used when both exist.
`MAIL_FROM` only means "the sender address" and is not needed with Gmail (the sender is
`GMAIL_ADDRESS`).
