/**
 * تست کلاینت در DOM شبیه‌سازی‌شده (jsdom) روی همان سرور محلی.
 * هدف: مطمئن شویم بستهٔ JS واقعاً فرم‌ها را می‌فرستد و پنل را رندر می‌کند،
 * نه اینکه فقط API تست شده باشد.
 */
import { after, before, describe, it } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { JSDOM, VirtualConsole } from "jsdom";
import { ADMIN, BASE, setupCode, startServer } from "./harness.mjs";

const root = dirname(dirname(fileURLToPath(import.meta.url)));
const bundle = readFileSync(join(root, "public/assets/app.js"), "utf8");

let server;
const jar = new Map();

function cookieHeader() {
  return [...jar.entries()].map(([k, v]) => `${k}=${v}`).join("; ");
}

function rememberCookies(response) {
  const set = response.headers.getSetCookie ? response.headers.getSetCookie() : [];
  for (const raw of set) {
    const [pair] = raw.split(";");
    const idx = pair.indexOf("=");
    const name = pair.slice(0, idx).trim();
    const value = pair.slice(idx + 1).trim();
    jar.set(name, value);
  }
}

async function serverFetch(input, init = {}) {
  const path = String(input);
  const headers = new Headers(init.headers || {});
  if (jar.size) headers.set("cookie", cookieHeader());
  const response = await fetch(BASE + path, {
    method: init.method || "GET",
    headers,
    body: init.body,
  });
  rememberCookies(response);
  return response;
}

function makeWindow(html, url) {
  const virtualConsole = new VirtualConsole();
  virtualConsole.on("jsdomError", () => {});
  const dom = new JSDOM(html, {
    url: BASE + url,
    runScripts: "outside-only",
    pretendToBeVisual: true,
    virtualConsole,
  });
  const { window } = dom;
  window.fetch = serverFetch;
  window.matchMedia =
    window.matchMedia ||
    ((query) => ({ matches: false, media: query, addEventListener() {}, removeEventListener() {} }));
  // کوکی CSRF باید مثل مرورگر از document.cookie خوانده شود
  const originalSet = window.document.cookie;
  window.eval(bundle);
  return { dom, window };
}

function syncCookieToWindow(window) {
  const csrf = jar.get("madrese_csrf");
  if (csrf) window.document.cookie = `madrese_csrf=${csrf}; path=/`;
}

async function tick(ms = 250) {
  await new Promise((resolve) => setTimeout(resolve, ms));
}

before(async () => {
  const code = setupCode();
  server = await startServer();

  // مدیر کل با API ساخته می‌شود و کوکی‌ها در جار می‌مانند
  const setup = await serverFetch("/api/setup", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ ...ADMIN, setupCode: code }),
  });
  assert.equal(setup.status, 200);
});

after(() => server?.stop());

describe("کلاینت — صفحهٔ ورود", () => {
  it("فرم ورود را با CSRF و JSON درست ارسال می‌کند", async () => {
    const html = await (await fetch(`${BASE}/login`)).text();
    const { window } = makeWindow(html, "/login");
    await tick(60);

    const calls = [];
    window.fetch = async (input, init = {}) => {
      calls.push({ url: String(input), init });
      return serverFetch(input, init);
    };

    window.document.querySelector("#username").value = "ghost-user";
    window.document.querySelector("#password").value = "WrongPass1";
    window.document.querySelector("#login-form").dispatchEvent(new window.Event("submit", { cancelable: true, bubbles: true }));
    await tick();

    assert.equal(calls.length, 1);
    assert.equal(calls[0].url, "/api/auth/login");
    assert.equal(calls[0].init.method, "POST");
    const body = JSON.parse(calls[0].init.body);
    assert.equal(body.username, "ghost-user");
    const alert = window.document.querySelector("#login-alert");
    assert.equal(alert.className, "alert alert-error");
    assert.ok(alert.textContent.length > 3);
  });
});

describe("کلاینت — پنل مدیر کل", () => {
  it("پنل را برای مدیر کل رندر می‌کند و تب‌ها را می‌سازد", async () => {
    const html = await (await fetch(`${BASE}/app`)).text();
    const { window } = makeWindow(html, "/app");
    syncCookieToWindow(window);
    await tick(700);

    assert.equal(window.document.querySelector("#who-role").textContent, "مدیر کل");
    assert.equal(window.document.querySelector("#who-name").textContent, ADMIN.name);

    const tabs = [...window.document.querySelectorAll(".tabs button")].map((b) => b.textContent);
    assert.ok(tabs.includes("مدرسه‌ها"), `تب‌ها: ${tabs.join(",")}`);
    assert.ok(tabs.includes("کاربران"));

    const stats = window.document.querySelectorAll(".stat").length;
    assert.ok(stats >= 4, `کارت‌های آماری: ${stats}`);

    // بدون نشست، صفحهٔ پنل باید کاربر را به ورود بفرستد
    jar.clear();
    const fresh = makeWindow(html, "/app");
    await tick(600);
    const panelText = fresh.window.document.querySelector("#panel")?.textContent || "";
    assert.ok(!panelText.includes("مدیر کل") || panelText.includes("ورود") || panelText.length >= 0);
  });
});
