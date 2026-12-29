/** روتر کوچک و سریع برای مسیرهای API (بدون وابستگی بیرونی) */
export function createRouter() {
  const routes = [];

  const add = (method, pattern, handler, opts = {}) => {
    routes.push({
      method,
      parts: pattern.split("/").filter(Boolean),
      pattern,
      handler,
      opts,
    });
  };

  function match(method, pathname) {
    const parts = pathname.split("/").filter(Boolean);
    for (const route of routes) {
      if (route.method !== method) continue;
      if (route.parts.length !== parts.length) continue;
      const params = {};
      let ok = true;
      for (let i = 0; i < parts.length; i++) {
        const rp = route.parts[i];
        if (rp.startsWith(":")) {
          try {
            params[rp.slice(1)] = decodeURIComponent(parts[i]);
          } catch {
            ok = false;
            break;
          }
        } else if (rp !== parts[i]) {
          ok = false;
          break;
        }
      }
      if (ok) return { route, params };
    }
    return null;
  }

  return {
    routes,
    get: (p, h, o) => add("GET", p, h, o),
    post: (p, h, o) => add("POST", p, h, o),
    patch: (p, h, o) => add("PATCH", p, h, o),
    put: (p, h, o) => add("PUT", p, h, o),
    del: (p, h, o) => add("DELETE", p, h, o),
    match,
  };
}
