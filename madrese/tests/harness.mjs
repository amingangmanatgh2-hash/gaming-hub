/** ابزار تست: اجرای wrangler dev محلی با پایگاه‌دادهٔ تازه و کلاینت HTTP با کوکی */
import { spawn } from "node:child_process";
import { existsSync, readFileSync, rmSync } from "node:fs";
import { createServer } from "node:net";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = dirname(dirname(fileURLToPath(import.meta.url)));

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

export function setupCode() {
  const file = join(root, ".dev.vars");
  if (!existsSync(file)) {
    throw new Error("فایل .dev.vars نیست؛ آن را از .dev.vars.example بسازید.");
  }
  const line = readFileSync(file, "utf8")
    .split("\n")
    .map((l) => l.trim())
    .find((l) => l.startsWith("SETUP_CODE="));
  if (!line) throw new Error("SETUP_CODE در .dev.vars تنظیم نشده است.");
  return line.slice("SETUP_CODE=".length).trim();
}

export async function startServer() {
  rmSync(join(root, ".wrangler/test-state"), { recursive: true, force: true });
  const proc = spawn(
    "npx",
    ["wrangler", "dev", "--ip", "127.0.0.1", "--port", String(PORT), "--local", "--persist-to", ".wrangler/test-state"],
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
  process.once("SIGINT", () => {
    cleanup();
    process.exit(1);
  });

  const deadline = Date.now() + 90_000;
  while (Date.now() < deadline) {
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
