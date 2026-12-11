package com.aminck.apkultra

/** Reference explanations; an actual cause is only asserted when scanner evidence supports it. */
object InstallErrorCatalog {
    data class Entry(val code: String, val severity: String, val causeFa: String, val repairFa: String, val solutionFa: String)
    val entries = listOf(
        Entry("INSTALL_PARSE_FAILED_NO_CERTIFICATES", "بحرانی", "گواهی امضای قابل‌قبول پیدا نشد یا ساختار امضا خراب است.", "قابل تعمیر خودکار نیست؛ امضای مجدد هویت توسعه‌دهندهٔ قبلی را بازنمی‌گرداند.", "نسخهٔ اصلی و امضاشده را از ناشر بگیرید یا با کلید مجاز همان برنامه امضا کنید."),
        Entry("INSTALL_PARSE_FAILED_BAD_MANIFEST", "زیاد", "Manifest قابل تجزیه نیست یا ساختار APK ناقص است.", "تغییر Manifest بدون ابزار بازسازی معتبر، امضا را باطل می‌کند؛ ترمیم خودکار انجام نمی‌شود.", "نسخهٔ معتبر را دوباره دریافت و اسکن کنید."),
        Entry("INSTALL_FAILED_INVALID_APK", "زیاد", "فایل APK نامعتبر، ناقص یا با نسخهٔ نصب‌کننده ناسازگار است.", "فقط خرابی قابل اثبات در بسته‌بندی ممکن است با بازسازی تخصصی اصلاح شود؛ این برنامه فایل اجرایی را دست‌کاری نمی‌کند.", "فایل را دوباره از منبع معتبر دریافت کنید؛ گزارش اسکن را بررسی کنید."),
        Entry("INSTALL_FAILED_OLDER_SDK", "زیاد", "حداقل نسخهٔ Android موردنیاز برنامه از SDK دستگاه بالاتر است.", "قابل تعمیر ایمن در APK نیست؛ کاهش minSdk می‌تواند سازگاری و امنیت را مختل کند.", "از نسخهٔ قدیمی‌تر و رسمی برنامه یا دستگاه سازگار استفاده کنید."),
        Entry("INSTALL_FAILED_NO_MATCHING_ABIS", "زیاد", "بسته کتابخانهٔ بومی سازگار با معماری دستگاه ندارد.", "فقط دریافت variant سازگار از ناشر راه‌حل مطمئن است؛ حذف یا جایگزینی کتابخانه خودکار انجام نمی‌شود.", "نسخهٔ arm64-v8a، armeabi-v7a یا x86 سازگار را از ناشر دریافت کنید."),
        Entry("INSTALL_FAILED_UPDATE_INCOMPATIBLE", "بحرانی", "گواهی نسخهٔ جدید با گواهی برنامهٔ نصب‌شده یکسان نیست.", "با کلید تازه نمی‌توان هویت ناشر قبلی را حفظ کرد؛ حذف برنامه ممکن است داده‌ها را پاک کند.", "به‌روزرسانی امضاشده توسط همان ناشر را نصب کنید؛ پیش از حذف از داده‌ها نسخهٔ پشتیبان بگیرید."),
        Entry("INSTALL_FAILED_VERSION_DOWNGRADE", "متوسط", "نسخهٔ APK از نسخهٔ نصب‌شده قدیمی‌تر است.", "تغییر versionCode یا دورزدن محدودیت نصب مجاز نیست.", "نسخهٔ جدیدتر رسمی را نصب کنید؛ downgrade را فقط ناشر و با مسیر پشتیبانی‌شده مدیریت کند."),
        Entry("INSTALL_FAILED_MISSING_SPLIT", "زیاد", "یک یا چند split لازم برای نصب در مجموعهٔ انتخاب‌شده وجود ندارد.", "یک split مستقل قابل ساخت نیست؛ نصب یک APK دلخواه این وابستگی را رفع نمی‌کند.", "همهٔ splitهای همان انتشار را از منبع معتبر دریافت و با نصب‌کنندهٔ split نصب کنید.")
    )
    fun find(code: String): Entry? = entries.firstOrNull { it.code == code }
}
