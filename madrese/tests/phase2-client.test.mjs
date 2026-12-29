/**
 * تست کلاینت فاز ۲ در DOM شبیه‌سازی‌شده (jsdom) روی سرور واقعی محلی.
 * هدف: مطمئن شویم خودِ رابط کاربری (زنگ‌ها، برنامهٔ هفتگی، ورود با کد کلاس،
 * کلاس زنده و پنل دانش‌آموز) کار می‌کند — نه فقط API.
 */
import { after, before, describe, it } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { JSDOM, VirtualConsole } from "jsdom";
import { ADMIN, BASE, startServer } from "./harness.mjs";

const root = dirname(dirname(fileURLToPath(import.meta.url)));
const bundle = readFileSync(join(root, "public/assets/app.js"), "utf8");

const TEHRAN_OFFSET_MIN = 210;
const pause = (ms = 250) => new Promise((resolve) => setTimeout(resolve, ms));

let server;
let cls;
let subject;
let teacherId;
let periodCount = 2;
let slotDay = 0;

function tehranNow() {
  const shifted = new Date(Date.now() + TEHRAN_OFFSET_MIN * 60000);
  return {
    day: (shifted.getUTCDay() + 1) % 7,
    minutes: shifted.getUTCHours() * 60 + shifted.getUTCMinutes(),
  };
}

function hhmm(minutes) {
  const total = ((minutes % 1440) + 1440) % 1440;
  return `${String(Math.floor(total / 60)).padStart(2, "0")}:${String(total % 60).padStart(2, "0")}`;
}

const clampMin = (v) => Math.max(0, Math.min(1439, v));

/**
 * زنگ‌هایی می‌سازد که «همین حالا» داخل آخرین زنگ باشد؛ چون ورود معلم فقط در
 * زنگ خودش مجاز است. نزدیک نیمه‌شب به یک زنگ کوتاه بسنده می‌کند.
 */
function schedulePeriods(now) {
  const m = now.minutes;
  if (m >= 60 && m <= 1400) {
    return [
      { start: hhmm(m - 40), end: hhmm(m - 25) },
      { start: hhmm(m - 5), end: hhmm(m + 30) },
    ];
  }
  return [{ start: hhmm(clampMin(m - 15)), end: hhmm(clampMin(m + 15)) }];
}

/** یک «مرورگر» ساده با کوکی مخصوص خودش */
function browser() {
  const jar = new Map();
  const session = {
    jar,
    async fetch(input, init = {}) {
      const headers = new Headers(init.headers || {});
      if (jar.size) headers.set("cookie", [...jar.entries()].map(([k, v]) => `${k}=${v}`).join("; "));
      if (init.body && !headers.has("content-type")) headers.set("content-type", "application/json");
      if (jar.has("madrese_csrf")) headers.set("x-csrf", jar.get("madrese_csrf"));
      headers.set("origin", BASE);
      const response = await fetch(BASE + String(input), { method: init.method || "GET", headers, body: init.body });
      const set = response.headers.getSetCookie ? response.headers.getSetCookie() : [];
      for (const raw of set) {
        const [pair] = raw.split(";");
        const idx = pair.indexOf("=");
        jar.set(pair.slice(0, idx).trim(), pair.slice(idx + 1).trim());
      }
      return response;
    },
    async post(path, body) {
      const res = await session.fetch(path, { method: "POST", body: JSON.stringify(body || {}) });
      return { status: res.status, data: await res.json().catch(() => null) };
    },
    async get(path) {
      const res = await session.fetch(path);
      return { status: res.status, data: await res.json().catch(() => null) };
    },
    async patch(path, body) {
      const res = await session.fetch(path, { method: "PATCH", body: JSON.stringify(body || {}) });
      return { status: res.status, data: await res.json().catch(() => null) };
    },
    async put(path, body) {
      const res = await session.fetch(path, { method: "PUT", body: JSON.stringify(body || {}) });
      return { status: res.status, data: await res.json().catch(() => null) };
    },
  };
  return session;
}

function makeWindow(html, path, session) {
  const virtualConsole = new VirtualConsole();
  virtualConsole.on("jsdomError", () => {});
  const dom = new JSDOM(html, {
    url: BASE + path,
    runScripts: "outside-only",
    pretendToBeVisual: true,
    virtualConsole,
  });
  const { window } = dom;
  window.fetch = (input, init) => session.fetch(input, init);
  window.matchMedia =
    window.matchMedia || ((query) => ({ matches: false, media: query, addEventListener() {}, removeEventListener() {} }));
  window.confirm = () => true;
  if (session.jar.has("madrese_csrf")) window.document.cookie = `madrese_csrf=${session.jar.get("madrese_csrf")}; path=/`;
  window.eval(bundle);
  return { dom, window };
}

async function openPage(session, path = "/app") {
  const html = await (await session.fetch(path)).text();
  return makeWindow(html, path, session);
}

async function waitFor(fn, timeout = 4000, step = 50) {
  const deadline = Date.now() + timeout;
  for (;;) {
    const value = await fn();
    if (value) return value;
    if (Date.now() > deadline) return value;
    await pause(step);
  }
}

let manager;
let teacher;
let student;

before(async () => {
  server = await startServer();

  const admin = browser();
  const setup = await admin.post("/api/setup", { ...ADMIN });
  assert.equal(setup.status, 200, JSON.stringify(setup.data));
  const school = (await admin.post("/api/admin/schools", { name: "دبیرستان UI", code: "uiui" })).data.school;

  const mres = await admin.post("/api/admin/managers", {
    schoolId: school.id,
    name: "مدیر رابط",
    mobile: "09121110001",
    username: "mgrui",
    email: "mgrui@example.com",
  });
  manager = browser();
  const mact = await manager.post("/api/auth/activate", { code: mres.data.activation.code, password: "Passw0rd1" });
  assert.equal(mact.status, 200, JSON.stringify(mact.data));

  const tres = await manager.post("/api/mgr/teachers", {
    name: "معلم رابط",
    mobile: "09121110002",
    username: "teacherui",
    email: "teacherui@example.com",
  });
  assert.equal(tres.status, 201, JSON.stringify(tres.data));
  teacherId = tres.data.teacher.id;
  teacher = browser();
  await teacher.post("/api/auth/activate", { code: tres.data.activation.code, password: "Passw0rd1" });

  subject = (await manager.post("/api/mgr/subjects", { name: "ریاضی" })).data.subject;
  cls = (await manager.post("/api/mgr/classes", { grade: 7, name: "هفتم الف" })).data.class;

  const now = tehranNow();
  slotDay = now.day;
  const periods = schedulePeriods(now);
  periodCount = periods.length;
  const saved = await manager.put("/api/mgr/periods", { periods });
  assert.equal(saved.status, 200, JSON.stringify(saved.data));

  // درس امروز معلم در آخرین زنگ (زنگی که همین حالا جریان دارد)
  const slot = await manager.post("/api/mgr/timetable", {
    classId: cls.id,
    day: now.day,
    periodIdx: periodCount,
    subjectId: subject.id,
    teacherId,
  });
  assert.equal(slot.status, 200, JSON.stringify(slot.data));

  // دانش‌آموز با کد کلاس (همان مسیری که رابط کاربری استفاده می‌کند)
  student = browser();
  const join = await student.post("/api/join", { classCode: cls.code, name: "سارا احمدی" });
  assert.equal(join.status, 200, JSON.stringify(join.data));
  assert.equal(join.data.status, "pending");

  const approve = await manager.post(`/api/mgr/class/${cls.id}/members/${join.data.user.id}/decide`, { approve: true });
  assert.equal(approve.status, 200);
});

after(() => server?.stop());

describe("کلاینت فاز ۲ — ورود دانش‌آموز با کد کلاس", () => {
  it("فرم /join کد و نام را می‌فرستد و پیام انتظار تأیید نشان می‌دهد", async () => {
    const guest = browser();
    const { window } = await openPage(guest, "/join");
    await pause(80);

    const calls = [];
    const original = window.fetch;
    window.fetch = (input, init) => {
      calls.push({ url: String(input), init });
      return original(input, init);
    };

    window.document.querySelector("#class-code").value = cls.code.toLowerCase();
    window.document.querySelector("#student-name").value = "رضا کریمی";
    window.document.querySelector("#join-form").dispatchEvent(new window.Event("submit", { cancelable: true, bubbles: true }));

    const alert = await waitFor(() => {
      const box = window.document.querySelector("#join-alert");
      return box && box.className.includes("alert-ok") ? box : null;
    });
    assert.ok(alert, "پیام موفقیت نمایش داده نشد");
    assert.match(alert.textContent, /تأیید/);
    assert.equal(calls.length, 1);
    assert.equal(calls[0].url, "/api/join");
    const body = JSON.parse(calls[0].init.body);
    assert.equal(body.classCode, cls.code.toLowerCase());
    assert.equal(body.name, "رضا کریمی");

    // درخواست واقعاً در سرور ثبت شده و در انتظار تأیید است
    const members = await manager.get(`/api/mgr/class/${cls.id}/members`);
    const pending = members.data.members.find((m) => m.name === "رضا کریمی");
    assert.ok(pending, "درخواست عضویت ثبت نشد");
    assert.equal(pending.status, "pending");
  });
});

describe("کلاینت فاز ۲ — پنل مدیر مدرسه", () => {
  it("زنگ‌ها را نشان می‌دهد و ذخیره می‌کند", async () => {
    const { window } = await openPage(manager, "/app");
    await waitFor(() => window.document.querySelector(".tabs button"));

    const tab = [...window.document.querySelectorAll(".tabs button")].find((b) => b.dataset.key === "periods");
    assert.ok(tab, "تب زنگ‌ها ساخته نشد");
    tab.click();
    const rows = await waitFor(() => {
      const found = window.document.querySelectorAll(".period-row");
      return found.length ? found : null;
    });
    assert.equal(rows.length, periodCount);

    const inputs = rows[0].querySelectorAll('input[type="time"]');
    assert.equal(inputs.length, 2);
    const nowMinutes = tehranNow().minutes;
    inputs[1].value = hhmm(Math.max(1, nowMinutes - 5));
    inputs[1].dispatchEvent(new window.Event("input", { bubbles: true }));

    const saveBtn = [...window.document.querySelectorAll(".btn")].find((b) => b.textContent === "ذخیرهٔ زنگ‌ها");
    assert.ok(saveBtn);
    saveBtn.click();
    await pause(400);

    const periods = await manager.get("/api/mgr/periods");
    assert.equal(periods.data.periods[0].end, inputs[1].value);
    // به حالت قبلی برگردانده می‌شود تا برنامهٔ تست به هم نریزد
    await manager.put("/api/mgr/periods", { periods: schedulePeriods(tehranNow()) });
  });

  it("برنامهٔ هفتگی را می‌چیند و خانه را با تعارض معلم رد می‌کند", async () => {
    const { window } = await openPage(manager, "/app");
    await waitFor(() => window.document.querySelector(".tabs button"));
    const tab = [...window.document.querySelectorAll(".tabs button")].find((b) => b.dataset.key === "timetable");
    tab.click();

    const cells = await waitFor(() => {
      const found = window.document.querySelectorAll(".tt-cell");
      return found.length ? found : null;
    });
    assert.equal(cells.length, 7 * periodCount);

    const filled = window.document.querySelectorAll(".tt-cell.filled");
    assert.ok(filled.length >= 1, "درس ذخیره‌شده در جدول دیده نمی‌شود");

    // یک خانهٔ خالی در روز بعد (امروز فقط یک درس دارد)
    const day = (slotDay + 1) % 7;
    const row = window.document.querySelectorAll("table.tt tbody tr")[day];
    const emptyCell = row.querySelectorAll(".tt-cell")[0];
    assert.ok(!emptyCell.className.includes("filled"));
    emptyCell.click();

    const subjectSelect = window.document.querySelector("#tt-subject");
    assert.ok(await waitFor(() => !window.document.querySelector(".card.hidden #tt-subject")));
    subjectSelect.value = String(subject.id);
    window.document.querySelector("#tt-teacher").value = String(teacherId);
    const saveBtn = [...window.document.querySelectorAll(".btn")].find((b) => b.textContent === "ذخیره در برنامه");
    saveBtn.click();
    await pause(500);

    const entries = await manager.get(`/api/mgr/timetable?classId=${cls.id}`);
    assert.ok(entries.data.entries.some((e) => Number(e.day) === day && Number(e.period_idx) === 1));

    // همان معلم در همان زنگ در کلاس دیگری ⇒ پیام تعارض، بدون ذخیره
    const other = (await manager.post("/api/mgr/classes", { grade: 8, name: "هشتم الف" })).data.class;
    const clash = await manager.post("/api/mgr/timetable", {
      classId: other.id,
      day,
      periodIdx: 1,
      subjectId: subject.id,
      teacherId,
    });
    assert.equal(clash.status, 409);
    assert.match(clash.data.error.message, /همین زنگ/);
  });
});

describe("کلاینت فاز ۲ — پنل معلم", () => {
  it("برنامهٔ امروز را نشان می‌دهد و کلاس زنده باز می‌شود", async () => {
    const { window } = await openPage(teacher, "/app");
    const heading = await waitFor(() => {
      const h2 = window.document.querySelector("#panel h2");
      return h2 && h2.textContent.includes("سلام") ? h2 : null;
    });
    assert.ok(heading, "پنل معلم رندر نشد");
    assert.match(heading.textContent, /معلم رابط/);

    const enterBtn = await waitFor(() =>
      [...window.document.querySelectorAll("button")].find((b) => b.textContent === "ورود به کلاس") || null,
    );
    assert.ok(enterBtn, "دکمهٔ ورود به کلاس نیست");
    enterBtn.click();

    const room = await waitFor(() => window.document.querySelector(".room"));
    assert.ok(room, "کارت کلاس زنده ساخته نشد");
    assert.match(room.textContent, /ریاضی/);

    // پیام معلم از طریق فرم ارسال می‌شود و در همان اتاق دیده می‌شود
    const input = room.querySelector(".composer-row input");
    await waitFor(() => !input.disabled);
    input.value = "سلام بچه‌ها، درس امروز ریاضی است";
    room.querySelector(".room-composer").dispatchEvent(new window.Event("submit", { cancelable: true, bubbles: true }));
    const bubble = await waitFor(() =>
      [...room.querySelectorAll(".msg-text")].find((n) => n.textContent.includes("درس امروز")) || null,
    );
    assert.ok(bubble, "پیام در کلاس زنده نمایش داده نشد؛ متن اتاق: " + room.textContent.slice(0, 300) + " || TOASTS: " + (window.document.querySelector(".toast-wrap")?.textContent || "-"));
    assert.ok(room.querySelector(".msg.mine"), "پیام خودم به‌درستی نشانه‌گذاری نشد");

    // ابزارهای مدیریتی برای معلم دیده می‌شوند
    assert.ok([...room.querySelectorAll("button")].some((b) => b.textContent.includes("قفل چت")));
    assert.ok([...room.querySelectorAll("button")].some((b) => b.textContent.includes("پایان کلاس")));
  });
});

describe("کلاینت فاز ۲ — پنل دانش‌آموز و کلاس زنده", () => {
  it("دانش‌آموز تأییدشده می‌تواند وارد اتاق شود و پاسخ دهد", async () => {
    const { window } = await openPage(student, "/app");
    const heading = await waitFor(() => {
      const h2 = window.document.querySelector("#panel h2");
      return h2 && h2.textContent.includes("سارا") ? h2 : null;
    });
    assert.ok(heading, "پنل دانش‌آموز رندر نشد");
    assert.match(window.document.querySelector("#panel").textContent, /هفتم الف/);
    assert.match(window.document.querySelector("#panel").textContent, /تأییدشده/);

    const enterBtn = await waitFor(() =>
      [...window.document.querySelectorAll("button")].find((b) => b.textContent === "ورود به کلاس") || null,
    );
    assert.ok(enterBtn, "دکمهٔ ورود دانش‌آموز نیست");
    enterBtn.click();

    const room = await waitFor(() => window.document.querySelector(".room"));
    assert.ok(room, "اتاق دانش‌آموز باز نشد");

    // پیام معلم که در تست قبلی فرستاده شد باید در تاریخچه باشد
    const history = await waitFor(() =>
      [...room.querySelectorAll(".msg-text")].find((n) => n.textContent.includes("درس امروز")) || null,
    );
    assert.ok(history, "تاریخچهٔ پیام‌ها به دانش‌آموز نرسید");

    // دانش‌آموز ابزار مدیریتی ندارد
    assert.ok(![...room.querySelectorAll("button")].some((b) => b.textContent.includes("قفل چت")));
    assert.ok(![...room.querySelectorAll("button")].some((b) => b.textContent.includes("پایان کلاس")));

    const input = room.querySelector(".composer-row input");
    await waitFor(() => !input.disabled);
    input.value = "ممنون استاد";
    room.querySelector(".room-composer").dispatchEvent(new window.Event("submit", { cancelable: true, bubbles: true }));
    const mine = await waitFor(() =>
      [...room.querySelectorAll(".msg.mine .msg-text")].find((n) => n.textContent.includes("ممنون استاد")) || null,
    );
    assert.ok(mine, "پیام دانش‌آموز در اتاق دیده نشد");
  });
});
