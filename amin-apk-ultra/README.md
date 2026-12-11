# AMIN APK ULTRA — پایهٔ بومی تشخیص APK

**توسعه‌دهنده: AMIN CK** · برنامهٔ Kotlin برای Android 8.0+ (API 26+) و Worker مستقل Cloudflare Workers AI.

> **وضعیت صادقانهٔ تحویل:** این مخزن یک برنامهٔ بومیِ اسکن فقط‌خواندنی و مسیر واقعیِ اختیاری برای تحلیل فراداده با Workers AI فراهم می‌کند. این نسخه هنوز تعمیر APK، امضا/تولید/واردکردن کلید، Deep Mode پانزده‌دقیقه‌ای، مقایسهٔ مدل‌ها یا تأیید نصب روی دستگاه واقعی را پیاده‌سازی نکرده است. APK نهایی هنوز در این محیط ساخته یا روی دستگاه آزمایش نشده است. هیچ‌یک از این قابلیت‌های ناتمام به‌عنوان موفق یا موجود نمایش داده نمی‌شوند.

## آنچه اکنون پیاده‌سازی شده است

- برنامهٔ بومی Kotlin با تم Material، چیدمان فارسی RTL، انتخاب زبان نمایشی English و Android حداقل API 26.
- انتخاب فایل با Storage Access Framework؛ کپی موقت در cache با سقف 1 GiB و حذف فایل موقت؛ ورودی اصلی فقط خوانده می‌شود.
- محاسبهٔ SHA-256؛ بررسی ZIP با سقف ورودی/حجم بازشده، CRC، ورودی تکراری، Manifest، DEX و ABI؛ دریافت فرادادهٔ بسته از parser خود Android؛ تلاش برای اعتبارسنجی امضای V1/V2/V3 با apksig برای SDK همین دستگاه.
- گزارش دستگاه شامل Android/SDK، ABI/معماری، RAM، فضای cache آزاد، ویژگی‌های دستگاه، مجوز app-specific نصب منابع ناشناخته و وضعیت نصب و محدودیت‌هایی که بدون مجوز نصب قابل بررسی نیستند.
- راهنمای فارسی هشت خطای رایج INSTALL_*؛ خطاهای وابسته به نسخهٔ نصب‌شده یا سیاست نصب دستگاه صریحاً «نامشخص» می‌مانند.
- اتصال اختیاری به Worker با HTTPS؛ فقط فرادادهٔ محدود و یافته‌های محلی ارسال می‌شوند، نه فایل APK یا کلید. Retry محدود برای خطاهای موقت، timeout، خطایابی JSON و وضعیت‌های واضح 429/502/503.
- Worker متصل به Workers AI و Durable Object محدودکنندهٔ نرخ (۲۰ درخواست در هر دقیقه برای IP هش‌شده؛ IP خام ذخیره نمی‌شود). پاسخ مدل باید از JSON schema محدود عبور کند. پاسخ نامعتبر یا inference ناموفق، خطاست نه موفقیت ساختگی.
- GitHub Actions برای تست، ساخت APK debug و آپلود artifact؛ workflow استقرار دستی و مستقل.

## محدودیت‌های اسکن و رفتار ایمنی

اسکن ZIP و سربرگ DEX به معنی تحلیل کامل بایت‌کد یا تفسیر کامل باینری Manifest نیست. اعتبارسنجی apksig صرفاً گزارش نتیجهٔ ابزار روی SDK انتخابی است، نه تضمین نصب‌پذیری. امضای V4 از این APK به‌تنهایی قابل تشخیص نیست؛ به فایل `.idsig` جداگانه نیاز دارد. تشخیص وابستگی split، خرابی امضا در برابر `NO_CERTIFICATES`، تعارض با برنامهٔ نصب‌شده، downgrade، محدودیت‌های مدیر دستگاه و فضای نصب نهایی ممکن است نامشخص بماند.

هیچ فایل APK تعمیر، بازامضا، نصب یا به‌روزرسانی نمی‌شود. AI فقط توصیهٔ غیرقابل‌اجرا می‌دهد؛ هر پاسخ آن دادهٔ غیرقابل اعتماد است. گرفتن کلید جدید هویت ناشر قبلی را حفظ نمی‌کند. برای نصب و امضای مجاز از ابزار رسمی و کلید تحت اختیار ناشر استفاده کنید.

## ساخت برنامه

نیازمندی CI/Android Studio: JDK 17، Android SDK 35، Gradle 8.9. از پوشهٔ `amin-apk-ultra` اجرا کنید:

```bash
gradle --no-daemon testDebugUnitTest assembleDebug
```

خروجی debug در `app/build/outputs/apk/debug/app-debug.apk` امضای توسعه دارد و برای انتشار عمومی نیست. مخزن Gradle wrapper ندارد. workflow CI فایل را به‌عنوان artifact می‌سازد و بارگذاری می‌کند؛ تا موفقیت CI artifact را APK آزمایش‌شده تلقی نکنید.

## استقرار Worker

1. Workflow دستی **Deploy AMIN APK Ultra Worker** از این نشانی اجرا می‌شود: <https://github.com/amingangmanatgh2-hash/gaming-hub/actions/workflows/amin-apk-ultra-deploy.yml>.
2. برای deploy، یک secret توکن Cloudflare با نخستین نام غیرخالی از `SEC`, `Sec`, `sec`, `SEc`, `SeC`, `sEc`, `seC`, `sEC`, یا `SEC2` و یک secret با نام دقیق `CF_ACCOUNT_ID` لازم است. مقدار secret در log چاپ نمی‌شود. **اگر هرکدام موجود نیست، workflow را اجرا نکنید؛** آن را در <https://github.com/amingangmanatgh2-hash/gaming-hub/settings/secrets/actions> تنظیم کنید و پس از آماده‌شدن secrets تأیید دهید.
3. secret توکن در workflow فقط برای استقرار استفاده می‌شود و به APK یا متغیر runtime Worker منتقل نمی‌شود. Workers AI از binding خود Cloudflare (`env.AI`) استفاده می‌کند و API token در برنامه نمی‌خواهد.
4. پس از deploy، در داشبورد Cloudflare فعال‌بودن Workers AI و دسترسی مدل را بررسی کنید. `AI_ENABLED` در `worker/wrangler.toml` عمداً `false` است؛ پس از کنترل هزینه و دسترسی آن را آگاهانه به `true` تغییر دهید و دوباره deploy کنید. `AI_MODEL` و `AI_TIMEOUT` قابل تنظیم‌اند. مدل فعلی تنها مقدار پیکربندی نمونه است، نه مدلی که در Cloudflare واقعی آزموده یا به‌عنوان بهترین انتخاب سنجیده شده باشد.
5. در برنامه URL عمومی Worker را وارد کنید، برای نمونه `https://<worker-domain>/diagnose`. هیچ bearer token در APK قرار ندهید. endpoint عمومی است و rate-limit پایه بر اساس IP دارد؛ پیش از عرضه عمومی، سهمیه و کنترل سوءاستفاده را در حساب Cloudflare بازبینی کنید.

## آزمون و وضعیت اعتبارسنجی

- Worker gateway: `node --test amin-apk-ultra/worker/test.mjs` — آزمون محلی با AI stub صرفاً اعتبارسنجی schema/خطا/rate-limit است و inference واقعی نیست.
- APK: `ArchiveInspectorTest` برای آرشیوهای کوچک آزمایشی؛ workflow `AMIN APK Ultra CI` تست و build را اجرا می‌کند.
- آزمایش Cloudflare واقعی، latency/cost و مقایسهٔ مدل‌ها، تست روی Androidهای واقعی، APKهای ناشر ثالث، سناریوهای signing/split/install و حافظهٔ کم هنوز انجام نشده‌اند.

## مرجع خطاهای نصب

`InstallErrorCatalog.kt` توضیح فارسی برای `INSTALL_PARSE_FAILED_NO_CERTIFICATES`, `INSTALL_PARSE_FAILED_BAD_MANIFEST`, `INSTALL_FAILED_INVALID_APK`, `INSTALL_FAILED_OLDER_SDK`, `INSTALL_FAILED_NO_MATCHING_ABIS`, `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, `INSTALL_FAILED_VERSION_DOWNGRADE` و `INSTALL_FAILED_MISSING_SPLIT` را نگه می‌دارد. توضیح مرجع، اثبات رخداد یا verification نتیجهٔ APK نیست.
