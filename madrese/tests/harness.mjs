/** ابزار تست: اجرای wrangler dev محلی با پایگاه‌دادهٔ تازه و کلاینت HTTP با کوکی */
import { spawn, execFileSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { rmSync } from "node:fs";
import { createServer } from "node:net";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = dirname(dirname(fileURLToPath(import.meta.url)));
export const PERSIST = ".wrangler/test-state";

/** یک پورت آزاد پیدا می‌کند تا اجرای هم‌زمان تست‌ها با سرور توسعه تداخل نکند */
function freePort() {
  return new Promise((resolve, reject) => {
    const srv = createServer();
    srv.unref();
    srv.on("error", reject);
    srv.listen(0, "127.0.0.1", () => {
      const { port } = srv.address();
      srv.close(() => resolve(port));
    });
  });
}

export const PORT = await freePort();
export const BASE = `http://127.0.0.1:${PORT}`;

/**
 * سرور محلی را بالا می‌آورد.
 * @param {{fresh?: boolean}} options  fresh=true یعنی پایگاه‌دادهٔ تست پاک شود
 */
export async function startServer({ fresh = true } = {}) {
  if (fresh) rmSync(join(root, PERSIST), { recursive: true, force: true });
  // کلید امضای توکن کلاس زنده در تست‌ها ساخته می‌شود تا تست وابسته به فایل
  // محلی و ناوردنیِ `.dev.vars` نباشد (روی GitHub Actions چنین فایلی وجود ندارد).
  const wsSecret = process.env.TEST_WS_SECRET || randomBytes(32).toString("base64url");
  const proc = spawn(
    "npx",
    [
      "wrangler",
      "dev",
      "--ip",
      "127.0.0.1",
      "--port",
      String(PORT),
      "--local",
      "--persist-to",
      PERSIST,
      "--var",
      `WS_SECRET:${wsSecret}`,
    ],
    {
      cwd: root,
      stdio: ["ignore", "pipe", "pipe"],
      detached: true, // گروه فرایند مستقل تا workerd هم با فرزندان بسته شود
      env: { ...process.env, WRANGLER_SEND_METRICS: "false", CI: "1" },
    },
  );

  let log = "";
  proc.stdout.on("data", (d) => (log += d.toString()));
  proc.stderr.on("data", (d) => (log += d.toString()));

  const cleanup = () => stop(proc);
  process.once("exit", cleanup);

  const deadline = Date.now() + 90_000;
  while (Date.now() < deadline) {
    if (proc.exitCode !== null) {
      throw new Error("wrangler dev پیش از آماده‌شدن بسته شد:\n" + log);
    }
    try {
      const res = await fetch(`${BASE}/api/health`);
      if (res.ok) return { proc, stop: () => stop(proc), log: () => log };
    } catch {
      /* سرور هنوز بالا نیامده */
    }
    await new Promise((resolve) => setTimeout(resolve, 400));
  }
  stop(proc);
  throw new Error("wrangler dev بالا نیامد:\n" + log);
}

export function stop(proc) {
  try {
    process.kill(-proc.pid, "SIGKILL");
  } catch {
    try {
      proc.kill("SIGKILL");
    } catch {
      /* نادیده */
    }
  }
}

/** اجرای SQL روی همان پایگاه‌دادهٔ محلی — فقط وقتی سرور خواب است */
export function d1(command) {
  return execFileSync(
    "npx",
    ["wrangler", "d1", "execute", "madrese-db", "--local", "--persist-to", PERSIST, "--command", command],
    { cwd: root, encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] },
  );
}

/** الانتظار تا آزاد شدن پورت پس از خاموش‌کردن سرور */
export async function waitForShutdown(ms = 15_000) {
  const deadline = Date.now() + ms;
  while (Date.now() < deadline) {
    try {
      await fetch(`${BASE}/api/health`, { signal: AbortSignal.timeout(500) });
    } catch {
      return;
    }
    await new Promise((resolve) => setTimeout(resolve, 250));
  }
}

/** کلاینت ساده با نگهداری کوکی و ارسال خودکار CSRF */
export function client() {
  const jar = new Map();

  async function request(method, path, body, extraHeaders = {}) {
    const headers = { accept: "application/json", ...extraHeaders };
    if (jar.size) headers.cookie = [...jar.entries()].map(([k, v]) => `${k}=${v}`).join("; ");
    if (body !== undefined) headers["content-type"] = "application/json";
    const csrf = jar.get("madrese_csrf");
    if (csrf && !("x-csrf" in headers)) headers["x-csrf"] = decodeURIComponent(csrf);

    const res = await fetch(BASE + path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    const setCookies = res.headers.getSetCookie ? res.headers.getSetCookie() : [];
    for (const raw of setCookies) {
      const [pair] = raw.split(";");
      const idx = pair.indexOf("=");
      const name = pair.slice(0, idx).trim();
      const value = pair.slice(idx + 1).trim();
      if (/max-age=0/i.test(raw)) jar.delete(name);
      else jar.set(name, value);
    }
    const text = await res.text();
    let data;
    try {
      data = JSON.parse(text);
    } catch {
      data = text;
    }
    return { status: res.status, data, headers: res.headers, setCookies };
  }

  return {
    jar,
    get: (path, headers) => request("GET", path, undefined, headers),
    post: (path, body, headers) => request("POST", path, body ?? {}, headers),
    patch: (path, body, headers) => request("PATCH", path, body ?? {}, headers),
    request,
  };
}

export const ADMIN = {
  name: "امین",
  mobile: "09121234567",
  username: "amin",
  email: "amin@example.com",
  password: "Passw0rd1",
};
