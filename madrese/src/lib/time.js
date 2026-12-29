/**
 * زمان محلی تهران و ابزارهای تقویم.
 * ایران از ۲۰۲۲ ساعت تابستانی ندارد؛ پس جابه‌جایی ثابت +۰۳:۳۰ کافی است و
 * به این ترتیب محاسبه در Worker ارزان و بدون کتابخانهٔ بیرونی است.
 */
export const TEHRAN_OFFSET_MIN = 210;
export const DAY_NAMES = ["شنبه", "یک‌شنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنج‌شنبه", "جمعه"];

export function tehranParts(now = Date.now()) {
  const shifted = new Date(now + TEHRAN_OFFSET_MIN * 60000);
  const day = (shifted.getUTCDay() + 1) % 7; // شنبه = ۰ … جمعه = ۶
  const minutes = shifted.getUTCHours() * 60 + shifted.getUTCMinutes();
  const y = shifted.getUTCFullYear();
  const m = String(shifted.getUTCMonth() + 1).padStart(2, "0");
  const d = String(shifted.getUTCDate()).padStart(2, "0");
  return { day, minutes, dateStr: `${y}-${m}-${d}`, dayName: DAY_NAMES[day], hhmm: minutesToHHMM(minutes) };
}

export function minutesToHHMM(minutes) {
  const total = ((Number(minutes) % 1440) + 1440) % 1440;
  return `${String(Math.floor(total / 60)).padStart(2, "0")}:${String(total % 60).padStart(2, "0")}`;
}

/** "08:00" یا "۸:۰۰" → دقیقه از نیمه‌شب */
export function hhmmToMinutes(value) {
  const normalized = String(value || "")
    .replace(/[۰-۹]/g, (ch) => String("۰۱۲۳۴۵۶۷۸۹".indexOf(ch)))
    .trim();
  const match = normalized.match(/^(\d{1,2}):(\d{2})$/);
  if (!match) return null;
  const h = Number(match[1]);
  const m = Number(match[2]);
  if (h > 23 || m > 59) return null;
  return h * 60 + m;
}

/** تاریخ و ساعت شمسی برای نمایش */
export function jalali(ms, { time = true } = {}) {
  if (!ms) return "-";
  try {
    return new Intl.DateTimeFormat("fa-IR", {
      calendar: "persian",
      dateStyle: "short",
      ...(time ? { timeStyle: "short" } : {}),
      timeZone: "Asia/Tehran",
    }).format(new Date(ms));
  } catch {
    return new Date(ms).toLocaleString("fa-IR");
  }
}

export function isoWeekdayFromDateStr(dateStr) {
  const [y, m, d] = String(dateStr).split("-").map(Number);
  return (new Date(Date.UTC(y, m - 1, d)).getUTCDay() + 1) % 7;
}
