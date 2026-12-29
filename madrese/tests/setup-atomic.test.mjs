/**
 * اتمیک‌بودن ثبت‌نام مدیر کل.
 * چند درخواست هم‌زمان روی یک پایگاه‌دادهٔ تازه فرستاده می‌شود؛ باید دقیقاً
 * یکی موفق شود و بقیه ۴۰۹/۴۱۰ بگیرند — نه دو مدیر کل.
 */
import { after, before, describe, it } from "node:test";
import assert from "node:assert/strict";
import { BASE, client, startServer } from "./harness.mjs";

let server;

before(async () => {
  server = await startServer();
});

after(() => server?.stop());

function candidate(index) {
  return {
    name: `متقاضی ${index}`,
    mobile: `0912123456${index}`,
    username: `user${index}`,
    email: `user${index}@example.com`,
    password: `Passw0rd${index}`,
  };
}

describe("راه‌اندازی اتمیک", () => {
  it("از ۸ درخواست هم‌زمان فقط یکی مدیر کل می‌شود", async () => {
    const attempts = Array.from({ length: 8 }, (_, i) => client().post("/api/setup", candidate(i)));
    const results = await Promise.all(attempts);

    const winners = results.filter((r) => r.status === 200);
    const losers = results.filter((r) => r.status !== 200);

    assert.equal(winners.length, 1, `تعداد برنده: ${winners.length}`);
    assert.equal(losers.length, 7);
    for (const loser of losers) {
      assert.ok([409, 410].includes(loser.status), `کد غیرمنتظره: ${loser.status} ${JSON.stringify(loser.data)}`);
    }

    // برنده باید بتواند وارد پنل شود
    const winnerName = winners[0].data.user.username;
    const login = await client().post("/api/auth/login", {
      username: winnerName,
      password: winnerPpassword(winners[0]),
    });
    assert.equal(login.status, 200, JSON.stringify(login.data));
    assert.equal(login.data.user.role, "super_admin");

    const list = await loginClient(login).get("/api/admin/users");
    const admins = list.data.users.filter((u) => u.role === "super_admin");
    assert.equal(admins.length, 1, "بیش از یک مدیر کل در پایگاه‌داده ثبت شده است");
  });

  it("پس از راه‌اندازی، وضعیت setupDone است و مسیر بسته می‌ماند", async () => {
    const status = await client().get("/api/setup/status");
    assert.equal(status.data.setupDone, true);
    assert.equal(status.data.setupOpen, false);

    const html = await (await fetch(`${BASE}/setup`)).text();
    assert.match(html, /اولین نفری که این فرم را پر کند/);
  });
});

function winnerPpassword(result) {
  const username = result.data.user.username;
  const index = Number(String(username).replace("user", ""));
  return `Passw0rd${index}`;
}

/** کلاینت تازه با استفاده از کوکی‌های پاسخ ورود */
function loginClient(loginResult) {
  const jar = new Map();
  for (const raw of loginResult.setCookies || []) {
    const [pair] = raw.split(";");
    const idx = pair.indexOf("=");
    jar.set(pair.slice(0, idx).trim(), pair.slice(idx + 1).trim());
  }
  return {
    get: (path) =>
      fetch(BASE + path, {
        headers: {
          cookie: [...jar.entries()].map(([k, v]) => `${k}=${v}`).join("; "),
          "x-csrf": decodeURIComponent(jar.get("madrese_csrf") || ""),
        },
      }).then(async (res) => ({ status: res.status, data: await res.json().catch(() => null) })),
  };
}
