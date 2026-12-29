/**
 * ورودی Worker «مدرسه».
 *  - /api/*  → API با بررسی نشست، نقش و CSRF
 *  - بقیه  → دارایی‌های استاتیک (Cloudflare Workers Static Assets، رایگان و نامحدود)
 */
import { handleApi } from "./api.js";

export { SchoolDO } from "./do/school.js";

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);

    if (url.pathname.startsWith("/api/")) {
      if (request.method === "OPTIONS") {
        return new Response(null, { status: 204, headers: { allow: "GET, POST, PATCH, DELETE" } });
      }
      return handleApi(request, env);
    }

    // مسیرهای استاتیک معمولاً بدون اجرای Worker سرو می‌شوند؛ این شاخه پشتیبان است.
    if (env.ASSETS) return env.ASSETS.fetch(request);
    return new Response("Not found", { status: 404 });
  },
};
