/**
 * اعتبارسنجی ورودی‌ها — همهٔ ورودی کاربر پیش از ذخیره از این‌جا می‌گذرد.
 */

const FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹";
const AR_DIGITS = "٠١٢٣٤٥٦٧٨٩";

/** تبدیل ارقام فارسی/عربی به لاتین (کاربر موبایل را با صفحه‌کلید فارسی هم می‌زند) */
export function toLatinDigits(input) {
  return String(input ?? "").replace(/[۰-۹٠-٩]/g, (d) => {
    const i = FA_DIGITS.indexOf(d);
    if (i >= 0) return String(i);
    return String(AR_DIGITS.indexOf(d));
  });
}

export function cleanText(value, max = 120) {
  return toLatinDigits(value)
    .replace(/[\u0000-\u001f\u007f]/g, " ")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, max);
}

/** موبایل ایران: 09xxxxxxxxx یا +989xxxxxxxxx یا 989xxxxxxxxx → +989xxxxxxxxx */
export function normalizeMobile(value) {
  let digits = toLatinDigits(value).replace(/[^\d+]/g, "");
  digits = digits.replace(/^\+/, "");
  if (digits.startsWith("0098")) digits = digits.slice(4);
  if (digits.startsWith("98") && digits.length === 12) digits = digits.slice(2);
  if (digits.startsWith("0")) digits = digits.slice(1);
  if (!/^9\d{9}$/.test(digits)) return null;
  return `+98${digits}`;
}

export function maskMobile(mobile) {
  if (!mobile) return "";
  const s = String(mobile);
  return s.length > 6 ? `${s.slice(0, 4)}***${s.slice(-3)}` : "***";
}

export function validUsername(value) {
  const u = String(value || "").trim().toLowerCase();
  return /^[a-z0-9][a-z0-9_.]{2,31}$/.test(u) ? u : null;
}

export function validEmail(value) {
  const e = String(value || "").trim().toLowerCase();
  if (!e) return null;
  return /^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}$/i.test(e) && e.length <= 190 ? e : null;
}

/** رمز عبور: حداقل ۸ نویسه، حداقل یک حرف و یک رقم (ساده برای بچه‌ها) */
export function checkPassword(value) {
  const p = String(value ?? "");
  if (p.length < 8) return "رمز عبور باید دست‌کم ۸ نویسه باشد.";
  if (p.length > 200) return "رمز عبور بیش از حد بلند است.";
  if (!/[A-Za-z\u0600-\u06FF]/.test(p)) return "رمز عبور باید دست‌کم یک حرف داشته باشد.";
  if (!/\d/.test(p)) return "رمز عبور باید دست‌کم یک رقم داشته باشد.";
  return null;
}

export function isRole(value, allowed) {
  return allowed.includes(value);
}

export const ROLES = {
  SUPER_ADMIN: "super_admin",
  MANAGER: "manager",
  TEACHER: "teacher",
  STUDENT: "student",
};
