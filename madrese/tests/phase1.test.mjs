/**
 * تست فاز ۱ — حساب‌ها، نقش‌ها، پنل‌ها، امنیت.
 * روی wrangler dev محلی (D1 + Durable Object واقعی) اجرا می‌شود، نه mock.
 */
import { after, before, describe, it } from "node:test";
import assert from "node:assert/strict";
import { ADMIN, BASE, client, startServer } from "./harness.mjs";

let server;
const admin = client();
let school;
let managerActivation;
let teacherActivation;
let managerClient;
let teacherClient;
let secondSchool;

before(async () => {
  server = await startServer();
});

after(() => server?.stop());

describe("فاز ۱ — راه‌اندازی و ورود", () => {
  it("وضعیت اولیه: راه‌اندازی نشده و مسیر باز است", async () => {
    const res = await client().get("/api/setup/status");
    assert.equal(res.status, 200);
    assert.equal(res.data.setupDone, false);
    assert.equal(res.data.setupOpen, true);
  });

  it("ورودی نامعتبر رد می‌شود (موبایل/ایمیل/رمز ضعیف)", async () => {
    const badMobile = await client().post("/api/setup", { ...ADMIN, mobile: "12345" });
    assert.equal(badMobile.status, 400);
    const badPass = await client().post("/api/setup", { ...ADMIN, password: "12345678" });
    assert.equal(badPass.data.error.code, "weak_password");
    const badEmail = await client().post("/api/setup", { ...ADMIN, email: "not-an-email" });
    assert.equal(badEmail.data.error.code, "invalid_email");
  });

  it("اولین ثبت‌نام بدون هیچ کدی مدیر کل می‌شود و نشست معتبر می‌گیرد", async () => {
    const res = await admin.post("/api/setup", { ...ADMIN });
    assert.equal(res.status, 200, JSON.stringify(res.data));
    assert.equal(res.data.user.role, "super_admin");
    const cookies = res.setCookies.join("|");
    assert.match(cookies, /madrese_sid=/);
    assert.match(cookies, /HttpOnly/i);
    assert.doesNotMatch(JSON.stringify(res.data), /pass_hash|pass_salt/);
  });

  it("پس از اولین ثبت‌نام، setup برای همیشه بسته است (۴۱۰) و ثبت‌نام آزاد ممکن نیست", async () => {
    const again = await client().post("/api/setup", { ...ADMIN, username: "other", email: "other@example.com" });
    assert.equal(again.status, 410);
    assert.equal(again.data.error.code, "setup_closed");

    const stranger = await client().post("/api/setup", {
      name: "غریبه",
      mobile: "09120000000",
      username: "stranger",
      email: "stranger@example.com",
      password: "Stranger123",
    });
    assert.equal(stranger.status, 410);

    const status = await client().get("/api/setup/status");
    assert.equal(status.data.setupDone, true);
    assert.equal(status.data.setupOpen, false);
  });

  it("ورود با رمز درست کار می‌کند و نشست قبلی هم معتبر می‌ماند", async () => {
    const fresh = client();
    const res = await fresh.post("/api/auth/login", { username: ADMIN.username, password: ADMIN.password });
    assert.equal(res.status, 200);
    assert.equal(res.data.user.role, "super_admin");
    const me = await fresh.get("/api/me");
    assert.equal(me.data.user.username, ADMIN.username);
  });

  it("ورود با رمز اشتباه پیام عمومی می‌دهد", async () => {
    const res = await client().post("/api/auth/login", { username: ADMIN.username, password: "WrongPass9" });
    assert.equal(res.status, 401);
    assert.equal(res.data.error.code, "bad_credentials");
  });
});

describe("فاز ۱ — مدیریت مدرسه و کد فعال‌سازی", () => {
  it("بدون نشست، پنل مدیر کل بسته است", async () => {
    const res = await client().get("/api/admin/overview");
    assert.equal(res.status, 401);
  });

  it("مدیر کل مدرسه می‌سازد", async () => {
    const res = await admin.post("/api/admin/schools", { name: "دبیرستان شهید بهشتی", code: "beheshti" });
    assert.equal(res.status, 201, JSON.stringify(res.data));
    school = res.data.school;
    assert.equal(school.code, "beheshti");
  });

  it("کد تکراری مدرسه رد می‌شود", async () => {
    const res = await admin.post("/api/admin/schools", { name: "تکراری", code: "beheshti" });
    assert.equal(res.status, 409);
  });

  it("مدیر مدرسه با شمارهٔ موبایل ساخته می‌شود و کد یک‌بارمصرف می‌گیرد", async () => {
    const res = await admin.post("/api/admin/managers", {
      schoolId: school.id,
      name: "خانم رضایی",
      mobile: "09351112233",
      username: "rezaei",
      email: "rezaei@example.com",
    });
    assert.equal(res.status, 201, JSON.stringify(res.data));
    managerActivation = res.data.activation.code;
    assert.match(managerActivation, /^[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$/);
    assert.equal(res.data.user.status, "pending");
  });

  it("کد فعال‌سازی در پایگاه‌داده به‌صورت هش است (کد خام جایی برنمی‌گردد)", async () => {
    const list = await admin.get(`/api/admin/users?schoolId=${school.id}`);
    assert.ok(!JSON.stringify(list.data).includes(managerActivation.replaceAll("-", "")));
  });

  it("مدیر مدرسه با کد فعال‌سازی رمز می‌سازد و وارد می‌شود", async () => {
    managerClient = client();
    const res = await managerClient.post("/api/auth/activate", {
      code: managerActivation.toLowerCase(),
      password: "Manager123",
    });
    assert.equal(res.status, 200, JSON.stringify(res.data));
    assert.equal(res.data.user.role, "manager");
    assert.equal(res.data.user.schoolId, school.id);
  });

  it("کد فعال‌سازی دوباره قابل استفاده نیست", async () => {
    const res = await client().post("/api/auth/activate", { code: managerActivation, password: "Another123" });
    assert.equal(res.status, 400);
    assert.equal(res.data.error.code, "bad_code");
  });

  it("مدیر مدرسه معلم اضافه می‌کند", async () => {
    const res = await managerClient.post("/api/mgr/teachers", {
      name: "آقای محمدی",
      mobile: "09121110000",
      username: "mohammadi",
      email: "mohammadi@example.com",
    });
    assert.equal(res.status, 201, JSON.stringify(res.data));
    teacherActivation = res.data.activation.code;
  });

  it("معلم با کد فعال می‌شود", async () => {
    teacherClient = client();
    const res = await teacherClient.post("/api/auth/activate", { code: teacherActivation, password: "Teacher123" });
    assert.equal(res.status, 200, JSON.stringify(res.data));
    assert.equal(res.data.user.role, "teacher");
  });
});

describe("فاز ۱ — کنترل دسترسی سمت سرور", () => {
  it("معلم به پنل مدیر کل و مدیر مدرسه دسترسی ندارد", async () => {
    const a = await teacherClient.get("/api/admin/overview");
    assert.equal(a.status, 403);
    const b = await teacherClient.get("/api/mgr/teachers");
    assert.equal(b.status, 403);
    const c = await teacherClient.post("/api/mgr/teachers", {
      name: "نفوذی",
      mobile: "09120000000",
      username: "hacker",
      email: "h@example.com",
    });
    assert.equal(c.status, 403);
  });

  it("مدیر مدرسه به پنل مدیر کل دسترسی ندارد", async () => {
    const res = await managerClient.get("/api/admin/overview");
    assert.equal(res.status, 403);
  });

  it("مدیر مدرسه فقط معلمان مدرسهٔ خودش را می‌بیند و نمی‌تواند کاربر مدرسهٔ دیگر را تغییر دهد", async () => {
    const created = await admin.post("/api/admin/schools", { name: "مدرسهٔ دوم", code: "dovom" });
    secondSchool = created.data.school;
    const other = await admin.post("/api/admin/managers", {
      schoolId: secondSchool.id,
      name: "مدیر دوم",
      mobile: "09351119999",
      username: "mgr2",
      email: "mgr2@example.com",
    });
    const otherClient = client();
    await otherClient.post("/api/auth/activate", { code: other.data.activation.code, password: "Manager223" });

    const otherTeachers = await otherClient.get("/api/mgr/teachers");
    assert.equal(otherTeachers.data.teachers.length, 0);

    const teachers = await managerClient.get("/api/mgr/teachers");
    assert.equal(teachers.data.teachers.length, 1);

    const foreignId = teachers.data.teachers[0].id;
    const attempt = await otherClient.patch(`/api/mgr/teachers/${foreignId}`, { status: "suspended" });
    assert.equal(attempt.status, 404);

    const resetAttempt = await otherClient.post(`/api/mgr/teachers/${foreignId}/reset-password`);
    assert.equal(resetAttempt.status, 404);
  });

  it("معلم فقط صفحات خودش را می‌بیند", async () => {
    const res = await teacherClient.get("/api/teacher/overview");
    assert.equal(res.status, 200);
    assert.equal(res.data.teacher.username, "mohammadi");
  });
});

describe("فاز ۱ — امنیت درخواست‌ها", () => {
  it("درخواست تغییردهنده بدون توکن CSRF رد می‌شود", async () => {
    const res = await managerClient.post(
      "/api/mgr/teachers",
      { name: "بدون سی‌اس‌آر‌اف", mobile: "09123334444", username: "nocsrf", email: "x@example.com" },
      { "x-csrf": "" },
    );
    assert.equal(res.status, 403);
    assert.equal(res.data.error.code, "csrf_failed");
  });

  it("Origin بیگانه رد می‌شود", async () => {
    const res = await managerClient.post(
      "/api/mgr/teachers",
      { name: "اورجین", mobile: "09123334455", username: "originx", email: "x@example.com" },
      { origin: "https://evil.example" },
    );
    assert.equal(res.status, 403);
    assert.equal(res.data.error.code, "bad_origin");
  });

  it("بدنهٔ غیر JSON پذیرفته نمی‌شود", async () => {
    const res = await managerClient.request("POST", "/api/mgr/teachers", undefined, {
      "content-type": "text/plain",
    });
    assert.equal(res.status, 415);
  });

  it("هدرهای امنیتی روی پاسخ‌های API هست", async () => {
    const res = await admin.get("/api/me");
    assert.equal(res.headers.get("x-frame-options"), "DENY");
    assert.equal(res.headers.get("cache-control"), "no-store");
    assert.equal(res.headers.get("x-content-type-options"), "nosniff");
  });

  it("محدودیت نرخ ورود فعال است", async () => {
    const attacker = client();
    let last;
    for (let i = 0; i < 10; i++) {
      // نام کاربری جداگانه تا سهمیهٔ ورود معلم واقعی مصرف نشود
      last = await attacker.post("/api/auth/login", { username: "rate-limit-target", password: `Wrong${i}pass` });
    }
    assert.equal(last.status, 429);
    assert.equal(last.data.error.code, "rate_limited");
  });

  it("تغییر رمز، نشست‌های دیگر را می‌بندد", async () => {
    const second = client();
    const login = await second.post("/api/auth/login", { username: "mohammadi", password: "Teacher123" });
    assert.equal(login.status, 200);

    const changed = await teacherClient.post("/api/auth/change-password", {
      currentPassword: "Teacher123",
      newPassword: "Teacher456",
    });
    assert.equal(changed.status, 200, JSON.stringify(changed.data));

    const stale = await second.get("/api/me");
    assert.equal(stale.data.user, null);

    const relogin = await client().post("/api/auth/login", { username: "mohammadi", password: "Teacher456" });
    assert.equal(relogin.status, 200);
  });

  it("خروج، نشست را باطل می‌کند", async () => {
    const temp = client();
    await temp.post("/api/auth/login", { username: "mohammadi", password: "Teacher456" });
    await temp.post("/api/auth/logout");
    const me = await temp.get("/api/me");
    assert.equal(me.data.user, null);
  });

  it("تعلیق معلم ورود را می‌بندد", async () => {
    const teachers = await managerClient.get("/api/mgr/teachers");
    const teacher = teachers.data.teachers[0];
    const suspended = await managerClient.patch(`/api/mgr/teachers/${teacher.id}`, { status: "suspended" });
    assert.equal(suspended.status, 200);
    const login = await client().post("/api/auth/login", { username: "mohammadi", password: "Teacher456" });
    assert.equal(login.status, 403);
    assert.equal(login.data.error.code, "suspended");
  });

  it("بازکردن مجدد معلم با کد تازه کار می‌کند", async () => {
    const teachers = await managerClient.get("/api/mgr/teachers");
    const teacher = teachers.data.teachers[0];
    await managerClient.patch(`/api/mgr/teachers/${teacher.id}`, { status: "active" });
    const reset = await managerClient.post(`/api/mgr/teachers/${teacher.id}/reset-password`);
    assert.equal(reset.status, 200);
    const fresh = client();
    const activated = await fresh.post("/api/auth/activate", {
      code: reset.data.activation.code,
      password: "Teacher789",
    });
    assert.equal(activated.status, 200, JSON.stringify(activated.data));
  });
});

describe("فاز ۱ — لاگ، مصرف و صفحه‌های ایستا", () => {
  it("گزارش رویدادها ثبت شده است", async () => {
    const res = await admin.get("/api/admin/audit?limit=50");
    assert.equal(res.status, 200);
    const actions = res.data.entries.map((e) => e.action);
    assert.ok(actions.includes("setup.completed"));
    assert.ok(actions.includes("auth.login"));
    assert.ok(actions.includes("school.created"));
    assert.ok(actions.includes("teacher.created"));
  });

  it("پنل مصرف سهمیه را برمی‌گرداند", async () => {
    const res = await admin.get("/api/admin/usage");
    assert.equal(res.status, 200);
    assert.equal(res.data.quota.workersRequestsPerDay, 100000);
    assert.ok(res.data.counters.logins >= 1);
  });

  it("صفحه‌های HTML سرو می‌شوند و فونت محلی دارند", async () => {
    const res = await fetch(`${BASE}/login`);
    assert.equal(res.status, 200);
    const html = await res.text();
    assert.match(html, /\/assets\/app\.css/);
    assert.match(html, /lang="fa"/);
    assert.match(html, /dir="rtl"/);
  });

  it("سرویس‌ورکر و مانیفست PWA موجود است", async () => {
    const sw = await fetch(`${BASE}/sw.js`);
    assert.equal(sw.status, 200);
    const manifest = await fetch(`${BASE}/manifest.webmanifest`);
    assert.equal(manifest.status, 200);
    const json = await manifest.json();
    assert.equal(json.dir, "rtl");
    assert.equal(json.lang, "fa");
  });

  it("هیچ منبعی از دامنهٔ بیرونی در صفحه‌ها بارگذاری نمی‌شود", async () => {
    for (const path of ["/", "/login", "/setup", "/activate", "/app"]) {
      const html = await (await fetch(BASE + path)).text();
      assert.doesNotMatch(html, /https?:\/\/(?!127\.0\.0\.1)/, `${path} به دامنهٔ بیرونی اشاره می‌کند`);
    }
  });

  it("فونت وزیرمتن با فایل محلی سرو می‌شود", async () => {
    const res = await fetch(`${BASE}/assets/fonts/arabic-400-normal.woff2`);
    assert.equal(res.status, 200);
    const buf = new Uint8Array(await res.arrayBuffer());
    assert.equal(String.fromCharCode(...buf.slice(0, 4)), "wOF2");
  });
});
