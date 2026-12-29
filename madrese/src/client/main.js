/**
 * کلاینت مدرسه — بدون هیچ وابستگی بیرونی و بدون درخواست به دامنهٔ سوم.
 * همهٔ متن کاربر با textContent نوشته می‌شود تا XSS ممکن نباشد.
 */

/* ───────────────────────── ابزارهای پایه ───────────────────────── */

import { openRoom } from "./room.js";

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));

export function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs || {})) {
    if (value === null || value === undefined || value === false) continue;
    if (key === "class") node.className = value;
    else if (key === "text") node.textContent = value;
    else if (key === "html") node.innerHTML = value; // فقط برای رشته‌های ثابت داخلی
    else if (key.startsWith("on") && typeof value === "function") {
      node.addEventListener(key.slice(2).toLowerCase(), value);
    } else if (key === "dataset") Object.assign(node.dataset, value);
    else node.setAttribute(key, value === true ? "" : String(value));
  }
  for (const child of children.flat()) {
    if (child === null || child === undefined || child === false) continue;
    node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return node;
}

function readCookie(name) {
  const match = document.cookie.split(";").map((s) => s.trim()).find((s) => s.startsWith(name + "="));
  return match ? decodeURIComponent(match.slice(name.length + 1)) : "";
}

class ApiError extends Error {
  constructor(message, status, code) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

export async function api(path, { method = "GET", body, timeout = 20000 } = {}) {
  const csrf = readCookie("madrese_csrf");
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeout);
  let res;
  try {
    res = await fetch(path, {
      method,
      credentials: "same-origin",
      headers: {
        accept: "application/json",
        ...(body ? { "content-type": "application/json" } : {}),
        ...(csrf ? { "x-csrf": csrf } : {}),
      },
      body: body ? JSON.stringify(body) : undefined,
      signal: controller.signal,
    });
  } catch {
    clearTimeout(timer);
    throw new ApiError("اتصال به سرور برقرار نشد. اینترنت را بررسی کنید.", 0, "network");
  }
  clearTimeout(timer);

  let data = null;
  try {
    data = await res.json();
  } catch {
    data = null;
  }
  if (!res.ok || data?.ok === false) {
    const message = data?.error?.message || "خطایی رخ داد. دوباره تلاش کنید.";
    if (res.status === 401 && !location.pathname.startsWith("/login")) {
      // نشست تمام شده است.
      setTimeout(() => location.replace("/login"), 600);
    }
    throw new ApiError(message, res.status, data?.error?.code);
  }
  return data;
}

export function toast(message, kind = "ok") {
  let wrap = $(".toast-wrap");
  if (!wrap) {
    wrap = el("div", { class: "toast-wrap", "aria-live": "polite" });
    document.body.append(wrap);
  }
  const node = el("div", { class: `toast ${kind === "error" ? "error" : ""}`, role: "status" }, message);
  wrap.append(node);
  setTimeout(() => node.remove(), kind === "error" ? 6000 : 3500);
}

function setAlert(container, message, kind = "error") {
  if (!container) return;
  container.textContent = message || "";
  container.className = message ? `alert alert-${kind}` : "hidden";
}

function busy(button, isBusy, labelWhenBusy = "کمی صبر کنید…") {
  if (!button) return;
  if (isBusy) {
    button.dataset.label = button.textContent;
    button.disabled = true;
    button.textContent = "";
    button.append(el("span", { class: "spinner" }), document.createTextNode(" " + labelWhenBusy));
  } else {
    button.disabled = false;
    button.textContent = button.dataset.label || button.textContent;
  }
}

/* ───────────────────────── پوسته و تم ───────────────────────── */

const THEME_KEY = "madrese_theme";

function applyTheme(theme) {
  const root = document.documentElement;
  if (theme === "dark" || theme === "light") root.dataset.theme = theme;
  else delete root.dataset.theme;
  try {
    if (theme) localStorage.setItem(THEME_KEY, theme);
    else localStorage.removeItem(THEME_KEY);
  } catch {
    /* حالت خصوصی مرورگر */
  }
  const btn = $("#theme-btn");
  if (btn) btn.textContent = (root.dataset.theme || (matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light")) === "dark" ? "☀️" : "🌙";
}

function initTheme() {
  let stored = null;
  try {
    stored = localStorage.getItem(THEME_KEY);
  } catch {
    stored = null;
  }
  applyTheme(stored);
  const btn = $("#theme-btn");
  if (btn) {
    btn.addEventListener("click", () => {
      const current = document.documentElement.dataset.theme || (matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light");
      applyTheme(current === "dark" ? "light" : "dark");
    });
  }
}

const ROLE_LABELS = {
  super_admin: "مدیر کل",
  manager: "مدیر مدرسه",
  teacher: "معلم",
  student: "دانش‌آموز",
};

const STATUS_LABELS = {
  active: "فعال",
  pending: "در انتظار فعال‌سازی",
  suspended: "غیرفعال",
  deleted: "حذف‌شده",
};

function statusBadge(status) {
  const kind = status === "active" ? "ok" : status === "pending" ? "warn" : "danger";
  return el("span", { class: `badge badge-${kind}` }, STATUS_LABELS[status] || status);
}

/* ───────────────────────── صفحات عمومی ───────────────────────── */

async function initLanding() {
  const target = $("#setup-slot");
  if (!target) return;
  try {
    const status = await api("/api/setup/status");
    if (!status.setupDone) {
      target.replaceChildren(
        el("div", { class: "alert alert-warn" },
          "سامانه هنوز راه‌اندازی نشده است. ",
          el("a", { href: "/setup" }, "راه‌اندازی اولیه"),
          " را انجام دهید.",
        ),
      );
    } else {
      target.replaceChildren();
    }
  } catch {
    target.textContent = "";
  }
}

function passwordField(id, label, hint) {
  return el(
    "div",
    { class: "field" },
    el("label", { for: id }, label, hint ? el("span", { class: "muted tiny" }, " " + hint) : null),
    el("input", { id, name: id, type: "password", autocomplete: "new-password", required: true, minlength: "8", dir: "ltr" }),
  );
}

async function initSetup() {
  const form = $("#setup-form");
  const alertBox = $("#setup-alert");
  const recoveryToken = new URLSearchParams(location.search).get("k");

  if (recoveryToken) {
    const note = $("#recovery-note");
    if (note) note.classList.remove("hidden");
  }

  try {
    const status = await api("/api/setup/status");
    if (!status.setupOpen && !recoveryToken) {
      form.replaceChildren();
      setAlert(
        alertBox,
        "سامانه قبلاً راه‌اندازی شده و این مسیر برای همیشه بسته است. از صفحهٔ ورود وارد شوید.",
        "warn",
      );
      alertBox.className = "alert alert-warn";
      return;
    }
  } catch {
    /* اگر وضعیت خوانده نشد، فرم بماند؛ سرور در هر حال تصمیم می‌گیرد */
  }

  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(form));
    if (data.password !== data.password2) return setAlert(alertBox, "دو رمز عبور یکسان نیستند.");
    const btn = $("button[type=submit]", form);
    busy(btn, true);
    try {
      await api("/api/setup", {
        method: "POST",
        body: {
          name: data.name,
          mobile: data.mobile,
          username: data.username,
          email: data.email,
          password: data.password,
          ...(recoveryToken ? { recoveryToken } : {}),
        },
      });
      location.replace("/app#/admin");
    } catch (err) {
      setAlert(alertBox, err.message);
      busy(btn, false);
    }
  });
}

async function initLogin() {
  const form = $("#login-form");
  const alertBox = $("#login-alert");
  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(form));
    const btn = $("button[type=submit]", form);
    busy(btn, true);
    setAlert(alertBox, "");
    try {
      const out = await api("/api/auth/login", { method: "POST", body: data });
      location.replace(out.redirect || "/app");
    } catch (err) {
      setAlert(alertBox, err.message);
      busy(btn, false);
    }
  });
}

async function initActivate() {
  const form = $("#activate-form");
  const alertBox = $("#activate-alert");
  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(form));
    if (data.password !== data.password2) return setAlert(alertBox, "دو رمز عبور یکسان نیستند.");
    const btn = $("button[type=submit]", form);
    busy(btn, true);
    setAlert(alertBox, "");
    try {
      const out = await api("/api/auth/activate", {
        method: "POST",
        body: { code: data.code, password: data.password },
      });
      toast("حساب شما فعال شد. خوش آمدید!");
      location.replace(out.redirect || "/app");
    } catch (err) {
      setAlert(alertBox, err.message);
      busy(btn, false);
    }
  });
}

/* ───────────────────────── پنل داخلی ───────────────────────── */

async function initJoin() {
  const form = $("#join-form");
  if (!form) return;
  const alertBox = $("#join-alert");

  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(form));
    const btn = $("button[type=submit]", form);
    busy(btn, true, "در حال ورود…");
    try {
      const res = await api("/api/join", {
        method: "POST",
        body: { classCode: String(data.classCode || "").trim(), name: String(data.name || "").trim() },
      });
      setAlert(alertBox, "");
      const msg = res.status === "approved"
        ? `خوش آمدید ${res.user.name}! در حال رفتن به کلاس…`
        : `درخواست شما برای کلاس «${res.className}» ثبت شد. تا تأیید معلم صبر کنید.`;
      if (alertBox) {
        alertBox.className = "alert alert-ok";
        alertBox.textContent = msg;
      }
      setTimeout(() => location.replace("/app"), 800);
    } catch (err) {
      setAlert(alertBox, err.message);
    } finally {
      busy(btn, false);
    }
  });
}

async function changePasswordDialog() {
  const wrap = el("div", { class: "card", id: "pw-card" },
    el("div", { class: "card-head" }, el("h2", {}, "تغییر رمز عبور")),
    el("div", { class: "alert hidden", id: "pw-alert" }),
    el("form", { id: "pw-form" },
      el("div", { class: "field" },
        el("label", { for: "cur" }, "رمز فعلی"),
        el("input", { id: "cur", name: "currentPassword", type: "password", required: true, dir: "ltr", autocomplete: "current-password" })) ,
      passwordField("newpw", "رمز جدید", "(حداقل ۸ نویسه، شامل حرف و رقم)"),
      el("div", { class: "btn-row" },
        el("button", { class: "btn btn-primary", type: "submit" }, "ذخیره"),
        el("button", { class: "btn", type: "button", onclick: () => wrap.remove() }, "بستن"))),
  );

  $("#panel").prepend(wrap);
  $("#pw-form").addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(event.target));
    const btn = $("button[type=submit]", event.target);
    busy(btn, true);
    try {
      const out = await api("/api/auth/change-password", {
        method: "POST",
        body: { currentPassword: data.currentPassword, newPassword: data.newpw },
      });
      toast(out.message || "رمز تغییر کرد.");
      wrap.remove();
    } catch (err) {
      setAlert($("#pw-alert"), err.message);
      busy(btn, false);
    }
  });
  wrap.scrollIntoView({ block: "nearest" });
}

function codeCard(title, code, expiresAt) {
  const copyBtn = el("button", { class: "btn btn-sm", type: "button" }, "کپی");
  copyBtn.addEventListener("click", async () => {
    try {
      await navigator.clipboard.writeText(code);
      toast("کد کپی شد.");
    } catch {
      toast("کپی نشد؛ کد را دستی انتخاب کنید.", "error");
    }
  });
  return el("div", { class: "card" },
    el("div", { class: "card-head" }, el("h2", {}, title), el("span", { class: "badge badge-warn" }, "فقط یک‌بار نمایش")),
    el("div", { class: "code" }, code),
    el("p", { class: "small muted", style: "margin-block-start:10px" },
      "این کد را حضوری به کاربر بدهید. کاربر با آن در صفحهٔ «فعال‌سازی حساب» رمز خودش را می‌سازد. ",
      expiresAt ? `اعتبار تا ${faDate(expiresAt)}.` : ""),
    el("div", { class: "btn-row" }, copyBtn));
}

function faDate(ms) {
  if (!ms) return "-";
  try {
    return new Intl.DateTimeFormat("fa-IR", {
      dateStyle: "short",
      timeStyle: "short",
      calendar: "persian",
      timeZone: "Asia/Tehran",
    }).format(new Date(ms));
  } catch {
    return new Date(ms).toLocaleString("fa-IR");
  }
}

function scrollTo(node) {
  try {
    node?.scrollIntoView?.({ block: "nearest", behavior: "smooth" });
  } catch {
    /* مرورگرهای خیلی قدیمی */
  }
}

function statCard(label, value) {
  return el("div", { class: "stat" }, el("div", { class: "num" }, String(value ?? 0)), el("div", { class: "lbl" }, label));
}

/* ─────────────── مدیر کل ─────────────── */

async function renderAdmin() {
  const panel = $("#panel");
  const overview = await api("/api/admin/overview");
  const c = overview.counts;

  panel.append(
    el("div", { class: "grid", style: "margin-bottom:14px" },
      statCard("مدرسه‌ها", c.schools),
      statCard("مدیران مدرسه", c.managers),
      statCard("معلمان", c.teachers),
      statCard("دانش‌آموزان", c.students),
      statCard("نشست‌های فعال", c.activeSessions)),
  );

  const tabs = el("div", { class: "tabs", role: "tablist" });
  const body = el("div");
  panel.append(tabs, body);

  const views = {
    schools: viewSchools,
    managers: viewManagers,
    users: viewUsers,
    audit: viewAudit,
    usage: viewUsage,
  };
  const labels = {
    schools: "مدرسه‌ها",
    managers: "مدیر مدرسه",
    users: "کاربران",
    audit: "گزارش رویدادها",
    usage: "مصرف و سهمیه",
  };

  let active = location.hash.replace("#/", "") || "schools";
  if (!views[active]) active = "schools";

  async function select(key) {
    active = key;
    for (const btn of $$("button", tabs)) btn.setAttribute("aria-selected", String(btn.dataset.key === key));
    body.replaceChildren(el("div", { class: "card center muted" }, el("span", { class: "spinner" }), " در حال بارگذاری…"));
    try {
      body.replaceChildren(await views[key]());
    } catch (err) {
      body.replaceChildren(el("div", { class: "alert alert-error" }, err.message));
    }
  }

  for (const [key, label] of Object.entries(labels)) {
    tabs.append(el("button", { type: "button", "data-key": key, onclick: () => select(key) }, label));
  }
  await select(active);
}

async function viewSchools() {
  const box = el("div");
  const alertBox = el("div", { class: "alert hidden" });
  const form = el("form", {},
    el("div", { class: "split split-2" },
      el("div", { class: "field" }, el("label", { for: "sname" }, "نام مدرسه"),
        el("input", { id: "sname", name: "name", required: true, placeholder: "مثلاً دبیرستان شهید بهشتی" })),
      el("div", { class: "field" }, el("label", { for: "scode" }, "کد مدرسه ", el("span", { class: "muted tiny" }, "(اختیاری، انگلیسی)")),
        el("input", { id: "scode", name: "code", dir: "ltr", placeholder: "beheshti" }))),
    el("button", { class: "btn btn-primary", type: "submit" }, "ساخت مدرسه"));

  const list = el("div");
  box.append(
    el("div", { class: "card" }, el("div", { class: "card-head" }, el("h2", {}, "مدرسهٔ تازه")), alertBox, form),
    el("div", { class: "card" }, el("div", { class: "card-head" }, el("h2", {}, "فهرست مدرسه‌ها")), list),
  );

  async function refresh() {
    const out = await api("/api/admin/schools");
    if (!out.schools.length) {
      list.replaceChildren(el("p", { class: "muted" }, "هنوز مدرسه‌ای ثبت نشده است."));
      return;
    }
    list.replaceChildren(el("ul", { class: "list" }, out.schools.map((school) =>
      el("li", { class: "item" },
        el("div", { class: "grow" },
          el("div", { class: "name" }, school.name, " ", school.status === "archived" ? el("span", { class: "badge" }, "بایگانی") : null),
          el("div", { class: "sub" }, `کد: ${school.code} · مدیر ${school.counts.managers} · معلم ${school.counts.teachers} · دانش‌آموز ${school.counts.students}`)),
        el("button", {
          class: "btn btn-sm",
          type: "button",
          onclick: async (event) => {
            const btn = event.currentTarget;
            busy(btn, true, "");
            try {
              await api(`/api/admin/schools/${school.id}`, { method: "PATCH", body: { status: school.status === "active" ? "archived" : "active" } });
              toast("وضعیت مدرسه تغییر کرد.");
              await refresh();
            } catch (err) {
              toast(err.message, "error");
              busy(btn, false);
            }
          },
        }, school.status === "active" ? "بایگانی" : "فعال‌سازی"))))
    );
  }

  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(form));
    const btn = $("button[type=submit]", form);
    busy(btn, true);
    try {
      await api("/api/admin/schools", { method: "POST", body: data });
      form.reset();
      setAlert(alertBox, "");
      toast("مدرسه ساخته شد.");
      await refresh();
    } catch (err) {
      setAlert(alertBox, err.message);
    } finally {
      busy(btn, false);
    }
  });

  await refresh();
  return box;
}

async function viewManagers() {
  const box = el("div");
  const alertBox = el("div", { class: "alert hidden" });
  const output = el("div");
  const schoolSelect = el("select", { id: "mschool", name: "schoolId", required: true });

  const form = el("form", {},
    el("div", { class: "field" }, el("label", { for: "mschool" }, "مدرسه"), schoolSelect),
    el("div", { class: "split split-2" },
      el("div", { class: "field" }, el("label", { for: "mname" }, "نام و نام خانوادگی"),
        el("input", { id: "mname", name: "name", required: true })),
      el("div", { class: "field" }, el("label", { for: "mmobile" }, "شمارهٔ موبایل"),
        el("input", { id: "mmobile", name: "mobile", dir: "ltr", inputmode: "tel", placeholder: "09121234567", required: true })),
      el("div", { class: "field" }, el("label", { for: "musername" }, "نام کاربری"),
        el("input", { id: "musername", name: "username", dir: "ltr", required: true, autocomplete: "off" })),
      el("div", { class: "field" }, el("label", { for: "memail" }, "ایمیل"),
        el("input", { id: "memail", name: "email", type: "email", dir: "ltr", required: true }))),
    el("button", { class: "btn btn-primary", type: "submit" }, "ساخت حساب مدیر و صدور کد"));

  box.append(
    el("div", { class: "card" }, el("div", { class: "card-head" }, el("h2", {}, "مدیر مدرسهٔ تازه")), alertBox, form),
    output,
  );

  const schools = await api("/api/admin/schools");
  const active = schools.schools.filter((s) => s.status === "active");
  if (!active.length) {
    schoolSelect.replaceChildren(el("option", { value: "" }, "ابتدا یک مدرسه بسازید"));
    $("button[type=submit]", form).disabled = true;
  } else {
    schoolSelect.replaceChildren(...active.map((s) => el("option", { value: String(s.id) }, s.name)));
  }

  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(form));
    const btn = $("button[type=submit]", form);
    busy(btn, true);
    try {
      const out = await api("/api/admin/managers", { method: "POST", body: data });
      form.reset();
      setAlert(alertBox, "");
      output.replaceChildren(codeCard("کد فعال‌سازی مدیر", out.activation.code, out.activation.expiresAt));
      output.scrollIntoView({ behavior: "smooth", block: "center" });
    } catch (err) {
      setAlert(alertBox, err.message);
    } finally {
      busy(btn, false);
    }
  });

  return box;
}

async function viewUsers() {
  const box = el("div");
  const alertBox = el("div", { class: "alert hidden" });
  const list = el("div");
  const q = el("input", { type: "search", placeholder: "جست‌وجوی نام، نام کاربری یا موبایل", dir: "auto" });
  const roleFilter = el("select", {},
    el("option", { value: "" }, "همهٔ نقش‌ها"),
    el("option", { value: "manager" }, "مدیر مدرسه"),
    el("option", { value: "teacher" }, "معلم"),
    el("option", { value: "student" }, "دانش‌آموز"),
    el("option", { value: "super_admin" }, "مدیر کل"));

  async function refresh() {
    const params = new URLSearchParams();
    if (q.value.trim()) params.set("q", q.value.trim());
    if (roleFilter.value) params.set("role", roleFilter.value);
    const out = await api(`/api/admin/users?${params}`);
    if (!out.users.length) {
      list.replaceChildren(el("p", { class: "muted" }, "کاربری پیدا نشد."));
      return;
    }
    list.replaceChildren(el("ul", { class: "list" }, out.users.map((u) => {
      const codeSlot = el("div");
      return el("li", { class: "item" },
        el("div", { class: "grow" },
          el("div", { class: "name" }, u.name, " ", statusBadge(u.status)),
          el("div", { class: "sub" },
            `${ROLE_LABELS[u.role] || u.role} · ${u.username || "-"} · ${u.mobile || "-"}`,
            u.schoolName ? ` · ${u.schoolName}` : "")),
        u.role !== "super_admin" ? el("div", { class: "btn-row" },
          el("button", {
            class: "btn btn-sm", type: "button",
            onclick: async (event) => {
              const btn = event.currentTarget;
              busy(btn, true, "");
              try {
                const out2 = await api(`/api/admin/users/${u.id}/reset-password`, { method: "POST" });
                codeSlot.replaceChildren(codeCard("کد تازه", out2.activation.code, out2.activation.expiresAt));
              } catch (err) {
                toast(err.message, "error");
              } finally {
                busy(btn, false);
              }
            },
          }, "کد رمز تازه"),
          el("button", {
            class: "btn btn-sm btn-danger", type: "button",
            onclick: async (event) => {
              const btn = event.currentTarget;
              busy(btn, true, "");
              try {
                await api(`/api/admin/users/${u.id}`, {
                  method: "PATCH",
                  body: { status: u.status === "active" ? "suspended" : "active" },
                });
                toast("وضعیت کاربر تغییر کرد.");
                await refresh();
              } catch (err) {
                toast(err.message, "error");
                busy(btn, false);
              }
            },
          }, u.status === "active" ? "غیرفعال" : "فعال")) : null,
        codeSlot);
    })));
  }

  let timer = null;
  q.addEventListener("input", () => {
    clearTimeout(timer);
    timer = setTimeout(refresh, 300);
  });
  roleFilter.addEventListener("change", refresh);

  box.append(
    el("div", { class: "card" }, el("div", { class: "card-head" }, el("h2", {}, "کاربران")), alertBox,
      el("div", { class: "split split-2", style: "margin-bottom:12px" }, q, roleFilter)),
    list);
  await refresh();
  return box;
}

async function viewAudit() {
  const out = await api("/api/admin/audit?limit=80");
  return el("div", { class: "card" },
    el("div", { class: "card-head" }, el("h2", {}, "آخرین رویدادها")),
    out.entries.length
      ? el("ul", { class: "list" }, out.entries.map((e) =>
        el("li", { class: "item" },
          el("div", { class: "grow" },
            el("div", { class: "name" }, e.action),
            el("div", { class: "sub" }, `${e.actorRole || "سیستم"} · ${e.target || "-"} · ${e.ip || "-"}`)),
          el("span", { class: "tiny muted" }, faDate(e.at)))))
      : el("p", { class: "muted" }, "رویدادی ثبت نشده است."));
}

async function viewUsage() {
  const out = await api("/api/admin/usage");
  const rows = [
    ["درخواست Worker در روز", out.quota.workersRequestsPerDay],
    ["سطر خوانده‌شدهٔ D1 در روز", out.quota.d1RowsReadPerDay],
    ["سطر نوشته‌شدهٔ D1 در روز", out.quota.d1RowsWrittenPerDay],
    ["درخواست Durable Object در روز", out.quota.doRequestsPerDay],
    ["Neuron هوش مصنوعی در روز", out.quota.workersAiNeuronsPerDay],
  ];
  return el("div", { class: "card" },
    el("div", { class: "card-head" }, el("h2", {}, "مصرف ۲۴ ساعت گذشته")),
    el("div", { class: "grid", style: "margin-bottom:14px" },
      statCard("ورود موفق", out.counters.logins),
      statCard("ورود ناموفق", out.counters.loginFailed),
      statCard("کد فعال‌سازی صادرشده", out.counters.activationCodes)),
    el("h3", {}, "سهمیهٔ رایگان Cloudflare"),
    el("div", { class: "table-wrap" }, el("table", {},
      el("thead", {}, el("tr", {}, el("th", {}, "منبع"), el("th", {}, "سقف روزانه"))),
      el("tbody", {}, rows.map(([label, value]) => el("tr", {}, el("td", {}, label), el("td", { dir: "ltr" }, String(value))))))),
    el("p", { class: "small muted", style: "margin-block-start:10px" }, out.note));
}

/* ─────────────── مدیر مدرسه ─────────────── */

const DAY_NAMES = ["شنبه", "یک‌شنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنج‌شنبه", "جمعه"];

function selectField(id, label, options, attrs = {}) {
  const select = el("select", { id, name: id, ...attrs });
  for (const opt of options) select.append(el("option", { value: String(opt.value) }, opt.label));
  return el("div", { class: "field" }, el("label", { for: id }, label), select);
}

async function renderManager() {
  const panel = $("#panel");
  const out = await api("/api/mgr/overview");
  $("#school-name").textContent = out.school.name;

  const statsBox = el("div", { class: "grid", style: "margin-bottom:14px" });
  panel.append(statsBox);

  const tabs = el("div", { class: "tabs", role: "tablist" });
  const body = el("div");
  panel.append(tabs, body);

  const views = {
    overview: viewManagerOverview,
    classes: viewClasses,
    timetable: viewTimetable,
    periods: viewPeriods,
    grants: viewGrants,
    teachers: viewTeachers,
  };
  const labels = {
    overview: "نمای کلی",
    classes: "کلاس‌ها و درس‌ها",
    timetable: "برنامهٔ هفتگی",
    periods: "زنگ‌ها",
    grants: "مجوز ورود",
    teachers: "معلمان",
  };

  async function refreshStats() {
    try {
      const data = await api("/api/mgr/school-stats");
      statsBox.replaceChildren(
        statCard("کلاس‌ها", data.counts.classes),
        statCard("درس‌ها", data.counts.subjects),
        statCard("زنگ‌ها", data.counts.periods),
        statCard("در انتظار تأیید", data.counts.pendingMembers),
        statCard("معلمان", data.counts.teachers));
      return data;
    } catch {
      statsBox.replaceChildren();
      return null;
    }
  }

  let active = location.hash.replace("#/", "") || "overview";
  if (!views[active]) active = "overview";

  async function select(key) {
    active = key;
    for (const btn of $$("button", tabs)) btn.setAttribute("aria-selected", String(btn.dataset.key === key));
    body.replaceChildren(el("div", { class: "card center muted" }, el("span", { class: "spinner" }), " در حال بارگذاری…"));
    try {
      body.replaceChildren(await views[key]());
    } catch (err) {
      body.replaceChildren(el("div", { class: "alert alert-error" }, err.message));
    }
    await refreshStats();
  }

  for (const [key, label] of Object.entries(labels)) {
    tabs.append(el("button", { type: "button", "data-key": key, onclick: () => select(key) }, label));
  }
  await refreshStats();
  await select(active);
}

async function viewManagerOverview() {
  const data = await api("/api/mgr/school-stats").catch(() => null);
  const box = el("div");
  const today = data?.today;
  box.append(
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "امروز"), el("span", { class: "badge" }, today?.dayName || "-")),
      el("p", { class: "muted" }, today ? `تاریخ ${today.date} · ساعت ${today.time} (تهران)` : "—"),
      el("ul", { class: "list" },
        el("li", { class: "item" }, el("div", { class: "grow" }, el("div", { class: "name" }, "۱. کلاس و درس بسازید"), el("div", { class: "sub" }, "از تب «کلاس‌ها و درس‌ها»"))),
        el("li", { class: "item" }, el("div", { class: "grow" }, el("div", { class: "name" }, "۲. زنگ‌ها را تنظیم کنید"), el("div", { class: "sub" }, "از تب «زنگ‌ها»؛ مثلاً ۴ زنگ ۴۵ دقیقه‌ای"))),
        el("li", { class: "item" }, el("div", { class: "grow" }, el("div", { class: "name" }, "۳. برنامهٔ هفتگی را بچینید"), el("div", { class: "sub" }, "از تب «برنامهٔ هفتگی»؛ تعارض معلم خودکار گرفته می‌شود"))),
        el("li", { class: "item" }, el("div", { class: "grow" }, el("div", { class: "name" }, "۴. کد کلاس را به دانش‌آموزان بدهید"), el("div", { class: "sub" }, "دانش‌آموز با کد و نامش وارد می‌شود و شما تأیید می‌کنید"))))));
  return box;
}

async function viewClasses() {
  const box = el("div");
  const alertBox = el("div", { class: "alert hidden" });
  const outBox = el("div");
  const list = el("div");
  const subjectList = el("div");

  const classForm = el("form", {},
    el("div", { class: "split split-2" },
      selectField("grade", "پایه", [
        { value: "7", label: "هفتم" },
        { value: "8", label: "هشتم" },
        { value: "9", label: "نهم" },
      ]),
      el("div", { class: "field" }, el("label", { for: "cname" }, "نام کلاس"),
        el("input", { id: "cname", name: "name", required: true, placeholder: "هفتم الف" }))),
    el("button", { class: "btn btn-primary", type: "submit" }, "ساخت کلاس"));

  const subjectForm = el("form", { class: "inline-form" },
    el("div", { class: "field" }, el("label", { for: "sname2" }, "نام درس"),
      el("input", { id: "sname2", name: "name", required: true, placeholder: "ریاضی" })),
    el("button", { class: "btn", type: "submit" }, "افزودن درس"));

  box.append(
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "کلاس تازه")),
      alertBox,
      classForm,
      outBox),
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "درس‌ها")),
      subjectForm,
      subjectList),
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "کلاس‌های مدرسه")),
      el("p", { class: "small muted" }, "کد کلاس را به دانش‌آموزان بدهید؛ دانش‌آموز با آن کد و نامش وارد می‌شود."),
      list),
  );

  async function refreshSubjects() {
    const data = await api("/api/mgr/subjects");
    if (!data.subjects.length) {
      subjectList.replaceChildren(el("p", { class: "muted" }, "هنوز درسی اضافه نشده است."));
      return;
    }
    subjectList.replaceChildren(el("p", { class: "small" }, data.subjects.map((s) => s.name).join(" · ")));
  }

  async function refreshClasses() {
    const data = await api("/api/mgr/classes");
    if (!data.classes.length) {
      list.replaceChildren(el("p", { class: "muted" }, "هنوز کلاسی ساخته نشده است."));
      return;
    }
    list.replaceChildren(el("ul", { class: "list" }, data.classes.map((c) => {
      const members = el("div", { class: "hidden" });
      return el("li", { class: "item" },
        el("div", { class: "grow" },
          el("div", { class: "name" }, c.name, " ", el("span", { class: `badge ${c.status === "active" ? "badge-ok" : "badge-danger"}` }, c.status === "active" ? "فعال" : "بایگانی")),
          el("div", { class: "sub" }, `پایه ${c.grade} · ${c.students} دانش‌آموز · ${c.pending} در انتظار تأیید · ${c.lessons} درس در برنامه`),
          el("div", { class: "sub" }, "کد کلاس: ", el("b", { dir: "ltr" }, c.code))),
        el("div", { class: "btn-row" },
          el("button", {
            class: "btn btn-sm", type: "button",
            onclick: async (event) => {
              const btn = event.currentTarget;
              if (!members.classList.contains("hidden")) {
                members.classList.add("hidden");
                return;
              }
              busy(btn, true, "");
              try {
                await renderMembers(c.id, members);
              } catch (err) {
                members.replaceChildren(el("div", { class: "alert alert-error" }, err.message));
              } finally {
                members.classList.remove("hidden");
                busy(btn, false);
              }
            },
          }, "اعضا"),
          el("button", {
            class: "btn btn-sm", type: "button",
            onclick: async () => {
              try {
                await navigator.clipboard?.writeText(c.code);
                toast("کد کلاس کپی شد.");
              } catch {
                toast(`کد کلاس: ${c.code}`);
              }
            },
          }, "کپی کد")),
        members);
    })));
  }

  async function renderMembers(classId, holder) {
    const data = await api(`/api/mgr/class/${classId}/members`);
    const pending = data.members.filter((m) => m.status === "pending");
    const approved = data.members.filter((m) => m.status === "approved");
    holder.replaceChildren(
      el("div", { class: "sub" }, "در انتظار تأیید:", " ", pending.length ? "" : "ندارد"),
      pending.length
        ? el("ul", { class: "list" }, pending.map((m) => el("li", { class: "item" },
          el("div", { class: "grow" }, el("div", { class: "name" }, m.name)),
          el("div", { class: "btn-row" },
            el("button", {
              class: "btn btn-sm btn-primary", type: "button",
              onclick: async (event) => {
                busy(event.currentTarget, true, "");
                try {
                  await api(`/api/mgr/class/${classId}/members/${m.user_id}/decide`, { method: "POST", body: { approve: true } });
                  toast("تأیید شد.");
                  await renderMembers(classId, holder);
                  await refreshClasses();
                } catch (err) {
                  toast(err.message, "error");
                  busy(event.currentTarget, false);
                }
              },
            }, "تأیید"),
            el("button", {
              class: "btn btn-sm btn-danger", type: "button",
              onclick: async (event) => {
                busy(event.currentTarget, true, "");
                try {
                  await api(`/api/mgr/class/${classId}/members/${m.user_id}/decide`, { method: "POST", body: { approve: false } });
                  toast("رد شد.");
                  await renderMembers(classId, holder);
                  await refreshClasses();
                } catch (err) {
                  toast(err.message, "error");
                  busy(event.currentTarget, false);
                }
              },
            }, "رد")))))
        : null,
      el("div", { class: "sub" }, `تأییدشده‌ها (${approved.length}): ${approved.map((m) => m.name).join("، ") || "—"}`));
  }

  classForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(classForm));
    const btn = $("button[type=submit]", classForm);
    busy(btn, true);
    try {
      const res = await api("/api/mgr/classes", { method: "POST", body: { grade: Number(data.grade), name: data.name } });
      classForm.reset();
      setAlert(alertBox, "");
      outBox.replaceChildren(el("div", { class: "alert alert-ok" },
        `کلاس «${res.class.name}» ساخته شد. کد کلاس: `, el("b", { dir: "ltr" }, res.class.code)));
      await refreshClasses();
    } catch (err) {
      setAlert(alertBox, err.message);
    } finally {
      busy(btn, false);
    }
  });

  subjectForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(subjectForm));
    try {
      await api("/api/mgr/subjects", { method: "POST", body: data });
      subjectForm.reset();
      toast("درس اضافه شد.");
      await refreshSubjects();
    } catch (err) {
      toast(err.message, "error");
    }
  });

  await Promise.all([refreshSubjects(), refreshClasses()]);
  return box;
}

async function viewPeriods() {
  const box = el("div");
  const alertBox = el("div", { class: "alert hidden" });
  const rows = el("div", { class: "periods" });
  let periods = (await api("/api/mgr/periods")).periods;

  function draw() {
    rows.replaceChildren(...periods.map((p, index) => el("div", { class: "period-row" },
      el("span", { class: "badge" }, `زنگ ${index + 1}`),
      el("input", { type: "time", value: p.start, "aria-label": `شروع زنگ ${index + 1}`, oninput: (e) => { periods[index].start = e.target.value; } }),
      el("span", {}, "تا"),
      el("input", { type: "time", value: p.end, "aria-label": `پایان زنگ ${index + 1}`, oninput: (e) => { periods[index].end = e.target.value; } }),
      el("button", {
        class: "link-btn danger", type: "button",
        onclick: () => {
          periods.splice(index, 1);
          draw();
        },
      }, "حذف"))));
    if (!periods.length) rows.append(el("p", { class: "muted" }, "زنگی تعریف نشده است."));
  }

  box.append(
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "زنگ‌های مدرسه"), el("span", { class: "badge" }, "هفته از شنبه")),
      alertBox,
      el("p", { class: "small muted" }, "ساعت‌ها به وقت تهران است. ترتیب زنگ‌ها از روی ساعت شروع مرتب می‌شود."),
      rows,
      el("div", { class: "btn-row", style: "margin-block-start:12px" },
        el("button", {
          class: "btn btn-sm", type: "button",
          onclick: () => {
            const last = periods[periods.length - 1];
            if (last) {
              const [h, m] = last.end.split(":").map(Number);
              const start = (h * 60 + m + 5) % 1440;
              const end = Math.min(1439, start + 45);
              const fmt = (v) => `${String(Math.floor(v / 60)).padStart(2, "0")}:${String(v % 60).padStart(2, "0")}`;
              periods.push({ start: fmt(start), end: fmt(end) });
            } else {
              periods.push({ start: "08:00", end: "08:45" });
            }
            draw();
          },
        }, "افزودن زنگ"),
        el("button", {
          class: "btn btn-primary btn-sm", type: "button",
          onclick: async (event) => {
            const btn = event.currentTarget;
            busy(btn, true);
            try {
              await api("/api/mgr/periods", { method: "PUT", body: { periods } });
              setAlert(alertBox, "");
              toast("زنگ‌ها ذخیره شد.");
            } catch (err) {
              setAlert(alertBox, err.message);
            } finally {
              busy(btn, false);
            }
          },
        }, "ذخیرهٔ زنگ‌ها"))),
  );

  draw();
  return box;
}

async function viewTimetable() {
  const box = el("div");
  const alertBox = el("div", { class: "alert hidden" });
  const [classesData, periodsData, subjectsData, teachersData] = await Promise.all([
    api("/api/mgr/classes"),
    api("/api/mgr/periods"),
    api("/api/mgr/subjects"),
    api("/api/mgr/teachers"),
  ]);
  const classes = classesData.classes;
  const periods = periodsData.periods;
  const subjects = subjectsData.subjects;
  const teachers = teachersData.teachers.filter((t) => t.status === "active");

  if (!classes.length || !periods.length || !subjects.length || !teachers.length) {
    box.append(el("div", { class: "card" },
      el("h2", {}, "اول پایه‌های برنامه را آماده کنید"),
      el("ul", { class: "list" },
        el("li", { class: "item" }, el("div", { class: "grow" }, `کلاس‌ها: ${classes.length}`)),
        el("li", { class: "item" }, el("div", { class: "grow" }, `درس‌ها: ${subjects.length}`)),
        el("li", { class: "item" }, el("div", { class: "grow" }, `زنگ‌ها: ${periods.length}`)),
        el("li", { class: "item" }, el("div", { class: "grow" }, `معلمان فعال: ${teachers.length}`))),
      el("p", { class: "small muted" }, "برای چیدن برنامه به هر چهار مورد نیاز است.")));
    return box;
  }

  const classSelect = el("select", { "aria-label": "کلاس" },
    classes.map((c) => el("option", { value: String(c.id) }, `${c.name} (پایه ${c.grade})`)));
  const gridWrap = el("div", { class: "table-wrap" });
  const editor = el("div", { class: "card hidden" });
  let selected = { day: 0, periodIdx: 1 };

  const subjectSelect = el("select", { id: "tt-subject" }, subjects.map((s) => el("option", { value: String(s.id) }, s.name)));
  const teacherSelect = el("select", { id: "tt-teacher" }, teachers.map((t) => el("option", { value: String(t.id) }, t.name)));
  const editorTitle = el("h2", {}, "ویرایش خانه");
  const saveBtn = el("button", { class: "btn btn-primary", type: "button" }, "ذخیره در برنامه");
  const clearBtn = el("button", { class: "btn btn-danger", type: "button" }, "خالی کردن این خانه");
  const cancelBtn = el("button", { class: "btn btn-ghost", type: "button", onclick: () => editor.classList.add("hidden") }, "بستن");
  editor.append(
    el("div", { class: "card-head" }, editorTitle),
    alertBox,
    el("div", { class: "split split-2" },
      el("div", { class: "field" }, el("label", { for: "tt-subject" }, "درس"), subjectSelect),
      el("div", { class: "field" }, el("label", { for: "tt-teacher" }, "معلم"), teacherSelect)),
    el("div", { class: "btn-row" }, saveBtn, clearBtn, cancelBtn));

  function openEditor(day, periodIdx, entry) {
    selected = { day, periodIdx };
    editorTitle.textContent = `${DAY_NAMES[day]} · زنگ ${periodIdx}`;
    if (entry) {
      subjectSelect.value = String(entry.subject_id);
      teacherSelect.value = String(entry.teacher_id);
    }
    editor.classList.remove("hidden");
    scrollTo(editor);
  }

  async function save(body) {
    busy(saveBtn, true);
    try {
      await api("/api/mgr/timetable", {
        method: "POST",
        body: { classId: Number(classSelect.value), day: selected.day, periodIdx: selected.periodIdx, ...body },
      });
      setAlert(alertBox, "");
      toast("برنامه ذخیره شد.");
      editor.classList.add("hidden");
      await drawGrid();
    } catch (err) {
      setAlert(alertBox, err.message);
    } finally {
      busy(saveBtn, false);
    }
  }

  saveBtn.addEventListener("click", () => save({ subjectId: Number(subjectSelect.value), teacherId: Number(teacherSelect.value) }));
  clearBtn.addEventListener("click", () => save({ subjectId: null }));
  classSelect.addEventListener("change", () => drawGrid());

  async function drawGrid() {
    const classId = Number(classSelect.value);
    const { entries } = await api(`/api/mgr/timetable?classId=${classId}`);
    const table = el("table", { class: "tt" });
    const headRow = el("tr", {}, el("th", {}, "روز"));
    for (const p of periods) headRow.append(el("th", {}, `زنگ ${p.idx}`, el("div", { class: "tiny muted" }, `${p.start}–${p.end}`)));
    table.append(el("thead", {}, headRow));

    const body = el("tbody");
    for (let day = 0; day < 7; day++) {
      const row = el("tr", {},
        el("th", { class: "tt-day" }, DAY_NAMES[day]));
      for (const p of periods) {
        const entry = entries.find((e) => Number(e.day) === day && Number(e.period_idx) === Number(p.idx));
        row.append(el("td", {},
          el("button", {
            class: `tt-cell${entry ? " filled" : ""}`,
            type: "button",
            title: entry ? `${entry.subject_name} — ${entry.teacher_name}` : "خالی",
            onclick: () => openEditor(day, Number(p.idx), entry),
          },
          entry ? el("b", {}, entry.subject_name) : "+",
          entry ? el("span", { class: "tiny muted" }, entry.teacher_name) : null)));
      }
      body.append(row);
    }
    table.append(body);
    gridWrap.replaceChildren(table);
  }

  box.append(
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "برنامهٔ هفتگی"), classSelect),
      el("p", { class: "small muted" }, "روی هر خانه بزنید تا درس و معلمش را انتخاب کنید. اگر معلم در همان زنگ کلاس دیگری داشته باشد، سامانه اجازه نمی‌دهد."),
      gridWrap),
    editor,
  );

  await drawGrid();
  return box;
}

async function viewGrants() {
  const box = el("div");
  const alertBox = el("div", { class: "alert hidden" });
  const list = el("div");
  const [teachersData, classesData, grantsData] = await Promise.all([
    api("/api/mgr/teachers"),
    api("/api/mgr/classes"),
    api("/api/mgr/grants"),
  ]);
  const teachers = teachersData.teachers.filter((t) => t.status === "active");
  const classes = classesData.classes;

  const form = el("form", {},
    el("div", { class: "split split-2" },
      selectField("grant-teacher", "معلم", teachers.map((t) => ({ value: t.id, label: t.name }))),
      selectField("grant-class", "کلاس", classes.map((c) => ({ value: c.id, label: c.name }))),
      el("div", { class: "field" }, el("label", { for: "grant-minutes" }, "مدت (دقیقه)"),
        el("input", { id: "grant-minutes", name: "minutes", type: "number", min: "5", max: "720", value: "60", dir: "ltr" })),
      el("div", { class: "field" }, el("label", { for: "grant-reason" }, "توضیح (اختیاری)"),
        el("input", { id: "grant-reason", name: "reason", placeholder: "مثلاً جانشینی امروز" }))),
    el("button", { class: "btn btn-primary", type: "submit" }, "صدور مجوز موقت"));

  function drawGrants(grants) {
    if (!grants.length) {
      list.replaceChildren(el("p", { class: "muted" }, "مجوز فعالی نیست. معلم بدون مجوز فقط در زنگ خودش وارد می‌شود."));
      return;
    }
    list.replaceChildren(el("ul", { class: "list" }, grants.map((g) => el("li", { class: "item" },
      el("div", { class: "grow" },
        el("div", { class: "name" }, `${g.teacher_name} → ${g.class_name}`),
        el("div", { class: "sub" }, `تا ${faDate(g.expires_at)}${g.reason ? " · " + g.reason : ""}`)),
      el("button", {
        class: "btn btn-sm btn-danger", type: "button",
        onclick: async (event) => {
          busy(event.currentTarget, true, "");
          try {
            await api(`/api/mgr/grants/${g.id}`, { method: "DELETE" });
            toast("مجوز لغو شد.");
            await refresh();
          } catch (err) {
            toast(err.message, "error");
            busy(event.currentTarget, false);
          }
        },
      }, "لغو")))));
  }

  async function refresh() {
    const data = await api("/api/mgr/grants");
    drawGrants(data.grants);
  }

  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(form));
    const btn = $("button[type=submit]", form);
    busy(btn, true);
    try {
      await api("/api/mgr/grants", {
        method: "POST",
        body: {
          teacherId: Number(data["grant-teacher"]),
          classId: Number(data["grant-class"]),
          minutes: Number(data.minutes),
          reason: data.reason,
        },
      });
      setAlert(alertBox, "");
      toast("مجوز صادر شد.");
      form.reset();
      await refresh();
    } catch (err) {
      setAlert(alertBox, err.message);
    } finally {
      busy(btn, false);
    }
  });

  box.append(
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "مجوز ورود موقت")),
      el("p", { class: "small muted" }, "معلم فقط در زنگ خودش وارد کلاس می‌شود. با این مجوز، برای مدت مشخص می‌تواند در کلاس دیگری هم حاضر شود."),
      alertBox, form),
    el("div", { class: "card" }, el("div", { class: "card-head" }, el("h2", {}, "مجوزهای فعال")), list),
  );

  drawGrants(grantsData.grants);
  return box;
}

async function viewTeachers() {
  const output = el("div");
  const alertBox = el("div", { class: "alert hidden" });
  const form = el("form", {},
    el("div", { class: "split split-2" },
      el("div", { class: "field" }, el("label", { for: "tname" }, "نام و نام خانوادگی"),
        el("input", { id: "tname", name: "name", required: true })),
      el("div", { class: "field" }, el("label", { for: "tmobile" }, "شمارهٔ موبایل"),
        el("input", { id: "tmobile", name: "mobile", dir: "ltr", inputmode: "tel", placeholder: "09121234567", required: true })),
      el("div", { class: "field" }, el("label", { for: "tusername" }, "نام کاربری"),
        el("input", { id: "tusername", name: "username", dir: "ltr", required: true, autocomplete: "off" })),
      el("div", { class: "field" }, el("label", { for: "temail" }, "ایمیل"),
        el("input", { id: "temail", name: "email", type: "email", dir: "ltr", required: true }))),
    el("button", { class: "btn btn-primary", type: "submit" }, "افزودن معلم و صدور کد فعال‌سازی"));

  const listBox = el("div");
  const box = el("div", {},
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "افزودن معلم"), el("span", { class: "badge" }, "بدون پیامک")),
      alertBox,
      el("p", { class: "small muted" }, "نام و نام کاربری و ایمیل ثبت می‌شود، ولی ورود معلم با کد یک‌بارمصرف و رمزی است که خودش می‌سازد."),
      form),
    output,
    el("div", { class: "card" }, el("div", { class: "card-head" }, el("h2", {}, "معلمان مدرسه")), listBox));

  async function refresh() {
    const data = await api("/api/mgr/teachers");
    if (!data.teachers.length) {
      listBox.replaceChildren(el("p", { class: "muted" }, "هنوز معلمی اضافه نشده است."));
      return;
    }
    listBox.replaceChildren(el("ul", { class: "list" }, data.teachers.map((t) => {
      const codeSlot = el("div");
      return el("li", { class: "item" },
        el("div", { class: "grow" },
          el("div", { class: "name" }, t.name, " ", statusBadge(t.status)),
          el("div", { class: "sub" }, `${t.username} · ${t.mobile} · ${t.email || "-"}`)),
        el("div", { class: "btn-row" },
          el("button", {
            class: "btn btn-sm", type: "button",
            onclick: async (event) => {
              const btn = event.currentTarget;
              busy(btn, true, "");
              try {
                const res = await api(`/api/mgr/teachers/${t.id}/reset-password`, { method: "POST" });
                codeSlot.replaceChildren(codeCard("کد تازه", res.activation.code, res.activation.expiresAt));
              } catch (err) {
                toast(err.message, "error");
              } finally {
                busy(btn, false);
              }
            },
          }, "کد رمز تازه"),
          el("button", {
            class: "btn btn-sm btn-danger", type: "button",
            onclick: async (event) => {
              const btn = event.currentTarget;
              busy(btn, true, "");
              try {
                await api(`/api/mgr/teachers/${t.id}`, {
                  method: "PATCH",
                  body: { status: t.status === "active" ? "suspended" : "active" },
                });
                toast("وضعیت معلم تغییر کرد.");
                await refresh();
              } catch (err) {
                toast(err.message, "error");
                busy(btn, false);
              }
            },
          }, t.status === "active" ? "غیرفعال" : "فعال")),
        codeSlot);
    })));
  }

  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(form));
    const btn = $("button[type=submit]", form);
    busy(btn, true);
    try {
      const res = await api("/api/mgr/teachers", { method: "POST", body: data });
      form.reset();
      setAlert(alertBox, "");
      output.replaceChildren(codeCard("کد فعال‌سازی معلم", res.activation.code, res.activation.expiresAt));
      await refresh();
    } catch (err) {
      setAlert(alertBox, err.message);
    } finally {
      busy(btn, false);
    }
  });

  await refresh();
  return box;
}

/* ─────────────── معلم ─────────────── */

async function renderTeacher() {
  const panel = $("#panel");
  const [out, schedule] = await Promise.all([api("/api/teacher/overview"), api("/api/teacher/schedule")]);
  $("#school-name").textContent = out.school?.name || "مدرسه";

  const liveSlot = el("div");
  panel.append(
    el("div", { class: "card" },
      el("div", { class: "card-head" },
        el("h2", {}, `سلام ${out.teacher.name} 👋`),
        el("span", { class: "badge" }, `${schedule.today.dayName} · ${schedule.today.time}`)),
      el("p", { class: "muted" }, "کلاس زنده فقط در زنگ خودتان باز می‌شود. برای وارد شدن روی دکمهٔ همان زنگ بزنید."),
      schedule.today.slots.length
        ? el("ul", { class: "list" }, schedule.today.slots.map((slot) => {
          const cell = el("div");
          const fmt = (m) => (m === null || m === undefined ? "—" : `${String(Math.floor(m / 60)).padStart(2, "0")}:${String(m % 60).padStart(2, "0")}`);
          return el("li", { class: "item" },
            el("div", { class: "grow" },
              el("div", { class: "name" }, `${slot.subject} — ${slot.className}`),
              el("div", { class: "sub" }, `زنگ ${slot.periodIdx} · ${fmt(slot.start)} تا ${fmt(slot.end)}${slot.substitute ? " · جانشین" : ""}`)),
            el("button", {
              class: "btn btn-sm btn-primary", type: "button",
              onclick: async (event) => {
                const btn = event.currentTarget;
                busy(btn, true, "در حال ورود…");
                try {
                  const room = openRoom({
                    classId: slot.classId,
                    className: `${slot.subject} — ${slot.className}`,
                    role: "teacher",
                    onExit: () => {
                      cell.replaceChildren();
                      refreshNow();
                    },
                  });
                  cell.replaceChildren(room.node);
                  liveSlot.replaceChildren();
                  scrollTo(cell);
                } catch (err) {
                  toast(err.message, "error");
                } finally {
                  busy(btn, false);
                }
              },
            }, "ورود به کلاس"),
            cell);
        }))
        : el("p", { class: "muted" }, "امروز در برنامهٔ شما کلاسی ثبت نشده است."),
      liveSlot));

  async function refreshNow() {
    try {
      const now = await api("/api/teacher/now");
      if (now.active) {
        liveSlot.replaceChildren(el("div", { class: "alert alert-ok" },
          `الان زنگ ${now.active.subject ?? ""} کلاس ${now.active.className ?? ""} است.`));
      }
    } catch {
      liveSlot.replaceChildren();
    }
  }

  panel.append(
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "برنامهٔ هفتگی من")),
      schedule.week.length
        ? el("div", { class: "table-wrap" }, el("table", { class: "tt" },
          el("thead", {}, el("tr", {}, el("th", {}, "روز"), el("th", {}, "زنگ"), el("th", {}, "کلاس"), el("th", {}, "درس"))),
          el("tbody", {}, schedule.week.map((row) => el("tr", {},
            el("th", { class: "tt-day" }, row.dayName),
            el("td", {}, String(row.periodIdx)),
            el("td", {}, row.className),
            el("td", {}, row.subject))))))
        : el("p", { class: "muted" }, "برنامه‌ای برای شما ثبت نشده است. از مدیر مدرسه بخواهید برنامه را تنظیم کند.")),
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, "حساب من")),
      el("ul", { class: "list" },
        el("li", { class: "item" }, el("div", { class: "grow" }, el("div", { class: "sub" }, "نام کاربری"), el("div", { class: "name", dir: "ltr" }, out.teacher.username))),
        el("li", { class: "item" }, el("div", { class: "grow" }, el("div", { class: "sub" }, "موبایل"), el("div", { class: "name", dir: "ltr" }, out.teacher.mobile || "-"))))),
  );

  await refreshNow();
}

/* ─────────────── دانش‌آموز ─────────────── */

async function renderStudent() {
  const panel = $("#panel");
  const state = await api("/api/student/state");
  $("#school-name").textContent = state.classes[0]?.schoolName || "مدرسه";
  const liveSlot = el("div");

  panel.append(
    el("div", { class: "card" },
      el("div", { class: "card-head" }, el("h2", {}, `سلام ${state.student.name} 👋`), el("span", { class: "badge" }, "دانش‌آموز")),
      state.classes.length
        ? el("ul", { class: "list" }, state.classes.map((c) => {
          const cell = el("div");
          const approved = c.status === "approved";
          return el("li", { class: "item" },
            el("div", { class: "grow" },
              el("div", { class: "name" }, c.name, " ",
                el("span", { class: `badge ${approved ? "badge-ok" : "badge-warn"}` },
                  approved ? "تأییدشده" : "در انتظار تأیید معلم")),
              el("div", { class: "sub" }, `پایه ${c.grade} · ${c.schoolName}${c.live ? " · کلاس زنده فعال" : ""}`)),
            el("button", {
              class: `btn btn-sm ${approved ? "btn-primary" : ""}`, type: "button",
              onclick: async () => {
                const room = openRoom({ classId: c.classId, className: c.name, role: "student", onExit: () => cell.replaceChildren() });
                cell.replaceChildren(room.node);
                scrollTo(cell);
              },
            }, approved ? "ورود به کلاس" : "بررسی وضعیت"),
            cell);
        }))
        : el("div", {},
          el("p", { class: "muted" }, "هنوز در کلاسی نیستید. کد کلاس را از معلم بگیرید."),
          el("a", { class: "btn btn-primary", href: "/join" }, "ورود با کد کلاس")),
      liveSlot),
  );

  const params = new URLSearchParams(location.search);
  if (params.get("class")) {
    const target = state.classes.find((c) => String(c.classId) === params.get("class"));
    if (target) {
      const room = openRoom({ classId: target.classId, className: target.name, role: "student", onExit: () => {} });
      liveSlot.replaceChildren(room.node);
    }
  }
}

/* ─────────────── راه‌اندازی پنل ─────────────── */

async function initApp() {
  const panel = $("#panel");
  panel.replaceChildren(el("div", { class: "card center muted" }, el("span", { class: "spinner" }), " در حال بارگذاری…"));

  let me;
  try {
    me = await api("/api/me");
  } catch (err) {
    panel.replaceChildren(el("div", { class: "alert alert-error" }, err.message));
    return;
  }
  if (!me.user) {
    location.replace("/login");
    return;
  }

  const user = me.user;
  $("#who-name").textContent = user.name;
  $("#who-role").textContent = ROLE_LABELS[user.role] || user.role;
  $("#school-name").textContent = me.school?.name || "مدیریت کل";
  $("#who-mobile").textContent = user.mobile || "";

  $("#logout-btn").addEventListener("click", async () => {
    try {
      await api("/api/auth/logout", { method: "POST" });
    } catch {
      /* حتی اگر خطا داد، کوکی‌ها پاک می‌شوند */
    }
    location.replace("/login");
  });
  $("#password-btn").addEventListener("click", changePasswordDialog);

  // دسترسی به تب بر اساس نقش فقط برای نمایش است؛ سرور هر درخواست را مستقل بررسی می‌کند.
  for (const node of $$("[data-role-only]")) {
    const allowed = node.dataset.roleOnly.split(",");
    node.hidden = !allowed.includes(user.role);
  }

  panel.replaceChildren();
  try {
    if (user.role === "super_admin") await renderAdmin();
    else if (user.role === "manager") await renderManager();
    else if (user.role === "teacher") await renderTeacher();
    else if (user.role === "student") await renderStudent();
    else panel.append(el("div", { class: "card" }, "نقش نامشخص"));
  } catch (err) {
    panel.append(el("div", { class: "alert alert-error" }, err.message));
  }
}

/* ───────────────────────── شروع ───────────────────────── */

const PAGES = {
  landing: initLanding,
  join: initJoin,
  setup: initSetup,
  login: initLogin,
  activate: initActivate,
  app: initApp,
};

function boot() {
  initTheme();
  const page = document.body.dataset.page || "landing";
  const init = PAGES[page];
  if (init) {
    Promise.resolve(init()).catch((err) => console.error(err));
  }
  if ("serviceWorker" in navigator && location.protocol === "https:") {
    navigator.serviceWorker.register("/sw.js").catch(() => {});
  }
}

if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", boot);
else boot();
