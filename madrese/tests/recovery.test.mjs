/**
 * بازیابی مدیر کل با توکن یک‌بارمصرف (مسیر GitHub).
 * سناریو: یک غریبه زودتر /setup را پر کرده است؛ صاحب سامانه از طریق
 * scripts/reset-super-admin.mjs توکن می‌گیرد و حساب را پس می‌گیرد.
 */
import { after, before, describe, it } from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { ADMIN, client, d1, startServer, waitForShutdown } from "./harness.mjs";

let server;
const TOKEN = "recovery-token-for-tests-0123456789abcdef";
const EXPIRED_TOKEN = "expired-recovery-token-0123456789";

function hash(token) {
  return createHash("sha256").update(token).digest("hex");
}

function insertRecovery(token, expiresInMs) {
  const now = Date.now();
  const sql = `INSERT INTO setup_recovery (token_hash, created_at, expires_at) VALUES ('${hash(token)}', ${now}, ${now + expiresInMs})`;
  for (let attempt = 0; attempt < 5; attempt++) {
    try {
      return d1(sql);
    } catch (err) {
      if (attempt === 4) throw err;
    }
  }
}

/** سرور را می‌خواباند، کار لازم را انجام می‌دهد و دوباره بالا می‌آورد */
async function withServerStopped(work) {
  server?.stop();
  await waitForShutdown();
  try {
    work();
  } finally {
    server = await startServer({ fresh: false });
  }
}

before(async () => {
  server = await startServer();
});

after(() => {
  server?.stop();
});

describe("بازیابی مدیر کل", () => {
  it("غریبه اول ثبت‌نام می‌کند و مدیر می‌شود", async () => {
    const res = await client().post("/api/setup", {
      name: "غریبه",
      mobile: "09120000000",
      username: "stranger",
      email: "stranger@example.com",
      password: "Stranger123",
    });
    assert.equal(res.status, 200);
    assert.equal(res.data.user.role, "super_admin");
  });

  it("بدون توکن، setup بسته است", async () => {
    const res = await client().post("/api/setup", { ...ADMIN });
    assert.equal(res.status, 410);
  });

  it("توکن نامعتبر رد می‌شود", async () => {
    const res = await client().post("/api/setup", { ...ADMIN, recoveryToken: "not-a-real-token" });
    assert.equal(res.status, 403);
    assert.equal(res.data.error.code, "bad_recovery");
  });

  it("با توکن معتبر، صاحب سامانه جای غریبه را می‌گیرد", async () => {
    await withServerStopped(() => insertRecovery(TOKEN, 60 * 60 * 1000));

    const res = await client().post("/api/setup", { ...ADMIN, recoveryToken: TOKEN });
    assert.equal(res.status, 200, JSON.stringify(res.data));
    assert.equal(res.data.user.username, "amin");
    assert.equal(res.data.recovered, true);

    // حساب قبلی (غریبه) باید حذف شده باشد
    const oldLogin = await client().post("/api/auth/login", { username: "stranger", password: "Stranger123" });
    assert.equal(oldLogin.status, 401);

    // و صاحب جدید باید بتواند وارد شود
    const newLogin = await client().post("/api/auth/login", { username: "amin", password: ADMIN.password });
    assert.equal(newLogin.status, 200);
    assert.equal(newLogin.data.user.role, "super_admin");
  });

  it("توکن بازیابی فقط یک‌بار کار می‌کند", async () => {
    const res = await client().post("/api/setup", { ...ADMIN, recoveryToken: TOKEN });
    assert.equal(res.status, 403);
    assert.equal(res.data.error.code, "bad_recovery");
  });

  it("توکن منقضی پذیرفته نمی‌شود", async () => {
    await withServerStopped(() => insertRecovery(EXPIRED_TOKEN, -60_000));
    const res = await client().post("/api/setup", { ...ADMIN, recoveryToken: EXPIRED_TOKEN });
    assert.equal(res.status, 403);
  });

  it("پس از بازیابی هم ثبت‌نام آزاد بسته است", async () => {
    const res = await client().post("/api/setup", {
      name: "نفر سوم",
      mobile: "09121112222",
      username: "third",
      email: "third@example.com",
      password: "Third1234",
    });
    assert.equal(res.status, 410);
  });
});
