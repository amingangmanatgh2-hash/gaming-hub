/**
 * کلاس زندهٔ مدرسه — WebSocket با پشتیبان HTTP.
 *
 * قاعده‌ها:
 *  • تصمیم دسترسی همیشه سمت سرور گرفته می‌شود؛ این فایل فقط نمایش و ارسال است.
 *  • اگر WebSocket وصل نشد یا وسط کار قطع شد، خودکار به حالت «پرس‌وجو» می‌رود:
 *    هر ۳۰ ثانیه یک‌بار /api/class/:id/poll و ارسال با /api/class/:id/send.
 *  • همهٔ متن‌ها با textContent نوشته می‌شوند تا هیچ ورودی کاربر به HTML تبدیل نشود.
 */
import { api, el, toast } from "./main.js";

const POLL_MS = 30_000;

function faTime(ms) {
  const d = new Date(ms);
  const hh = String(d.getHours()).padStart(2, "0");
  const mm = String(d.getMinutes()).padStart(2, "0");
  return `${hh}:${mm}`;
}

function remaining(ms) {
  const total = Math.max(0, Math.round(ms / 1000));
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${m}:${String(s).padStart(2, "0")}`;
}

/**
 * نمایش کلاس زنده در یک ظرف.
 * @param {object} options
 * @param {number} options.classId
 * @param {string} [options.className]
 * @param {"teacher"|"manager"|"student"} options.role
 * @param {() => void} [options.onExit]
 */
export function openRoom({ classId, className = "", role, onExit }) {
  const canManage = role === "teacher" || role === "manager";

  const log = el("div", { class: "room-log", role: "log", "aria-live": "polite" });
  const timer = el("span", { class: "badge" }, "…");
  const pinBar = el("div", { class: "room-pin hidden" });
  const noteBar = el("div", { class: "room-note hidden" });
  const handsBar = el("div", { class: "room-hands hidden" });
  const presence = el("span", { class: "small muted" }, "");
  const socketBadge = el("span", { class: "badge badge-warn" }, "اتصال…");
  const replyBox = el("div", { class: "reply-box hidden" });
  const input = el("input", {
    type: "text",
    placeholder: "پیام خود را بنویسید…",
    maxlength: "1000",
    autocomplete: "off",
    "aria-label": "متن پیام",
  });
  const sendBtn = el("button", { class: "btn btn-primary btn-sm", type: "submit" }, "ارسال");
  const handBtn = el("button", { class: "btn btn-sm", type: "button" }, "✋ دستم را بالا می‌برم");
  const composer = el("form", { class: "room-composer" }, replyBox, el("div", { class: "composer-row" }, input, sendBtn), el("div", { class: "btn-row" }, handBtn));

  const manageBar = el("div", { class: "room-bar" });
  const head = el("div", { class: "card-head" },
    el("h2", {}, className || "کلاس زنده"),
    socketBadge,
    timer,
    el("button", { class: "btn btn-sm btn-ghost", type: "button", onclick: () => exit() }, "بازگشت"));
  const card = el("div", { class: "card room" }, head, presence, handsBar, pinBar, noteBar, log, composer);
  const wrap = el("div", {}, card);

  let ws = null;
  let token = "";
  let endsAt = 0;
  let closed = false;
  let pollTimer = null;
  let cursor = 0;
  let me = { userId: 0, role, name: "" };
  let replyTo = null;
  let locked = false;
  let slowSeconds = 0;
  let lastSent = 0;
  let ready = false;
  const messages = new Map();
  const msgIndex = [];

  /* ───────────── نمایش پیام‌ها ───────────── */

  function renderMessage(m) {
    const mine = Number(m.userId) === Number(me.userId);
    const node = el("div", { class: `msg${mine ? " mine" : ""}${m.pinned ? " pinned" : ""}`, dataset: { id: String(m.id) } });
    const headLine = el("div", { class: "msg-head" },
      el("span", { class: "msg-name" }, `${m.name || "کاربر"}${m.role === "teacher" ? " · معلم" : m.role === "manager" ? " · مدیر" : ""}`),
      el("span", { class: "msg-time" }, faTime(m.at)));
    node.append(headLine);

    if (m.replyTo?.id) {
      node.append(el("div", { class: "msg-reply" },
        el("span", { class: "msg-reply-name" }, m.replyTo.name || "پیام"),
        el("span", {}, m.replyTo.text || "پیام حذف‌شده")));
    }
    node.append(el("div", { class: "msg-text" }, m.deleted ? "این پیام حذف شد." : m.text));

    const actions = el("div", { class: "msg-actions" });
    if (!m.deleted) {
      actions.append(el("button", {
        class: "link-btn", type: "button",
        onclick: () => { replyTo = { id: m.id, name: m.name, text: m.text }; drawReply(); input.focus(); },
      }, "پاسخ"));
    }
    if (canManage && !m.deleted) {
      actions.append(el("button", {
        class: "link-btn", type: "button",
        onclick: () => act("pin", { id: m.id }),
      }, m.pinned ? "برداشتن سنجاق" : "سنجاق"));
      actions.append(el("button", {
        class: "link-btn danger", type: "button",
        onclick: () => act("del", { id: m.id }),
      }, "حذف"));
    }
    if (actions.childNodes.length) node.append(actions);
    return node;
  }

  function addMessage(m, { scroll = true } = {}) {
    if (messages.has(m.id)) return;
    messages.set(m.id, m);
    msgIndex.push(m);
    log.append(renderMessage(m));
    cursor = Math.max(cursor, Number(m.id) || 0);
    while (log.childElementCount > 300) log.firstElementChild.remove();
    if (m.pinned) showPinned(m);
    if (scroll) log.scrollTop = log.scrollHeight;
  }

  function patchMessage(id, patch) {
    const m = messages.get(id);
    if (!m) return;
    Object.assign(m, patch);
    const node = log.querySelector(`.msg[data-id="${id}"]`);
    if (node) node.replaceWith(renderMessage(m));
  }

  function showPinned(m) {
    pinBar.replaceChildren(
      el("span", { class: "badge" }, "📌 سنجاق‌شده"),
      el("span", { class: "grow" }, `${m.name}: ${m.text}`),
      canManage ? el("button", { class: "link-btn", type: "button", onclick: () => act("pin", { id: m.id }) }, "برداشتن") : null);
    pinBar.classList.remove("hidden");
  }

  function drawHands(list) {
    if (!list?.length) {
      handsBar.classList.add("hidden");
      handsBar.replaceChildren();
      return;
    }
    handsBar.classList.remove("hidden");
    handsBar.replaceChildren(
      el("span", { class: "badge badge-warn" }, `✋ ${list.length} دست بالا`),
      el("span", { class: "small" }, list.map((h) => h.name).join("، ")),
      canManage
        ? el("button", { class: "link-btn", type: "button", onclick: () => act("clearHands", {}) }, "پاک‌کردن")
        : null);
  }

  function drawReply() {
    if (!replyTo) {
      replyBox.classList.add("hidden");
      replyBox.replaceChildren();
      return;
    }
    replyBox.classList.remove("hidden");
    replyBox.replaceChildren(
      el("span", { class: "small" }, `پاسخ به ${replyTo.name}: ${String(replyTo.text).slice(0, 60)}`),
      el("button", {
        class: "link-btn", type: "button",
        onclick: () => { replyTo = null; drawReply(); },
      }, "لغو"));
  }

  function setNote(text, kind = "info") {
    if (!text) {
      noteBar.classList.add("hidden");
      noteBar.replaceChildren();
      return;
    }
    noteBar.className = `room-note alert alert-${kind}`;
    noteBar.replaceChildren(el("span", {}, text));
  }

  function setStatus(text, ok) {
    socketBadge.textContent = text;
    socketBadge.className = `badge ${ok ? "badge-ok" : "badge-warn"}`;
  }

  function updateLockUi() {
    input.disabled = !ready || (locked && !canManage);
    if (canManage) drawManageBar();
  }

  function drawManageBar() {
    manageBar.replaceChildren(
      el("button", { class: "btn btn-sm", type: "button", onclick: () => act("lock", { value: !locked }) }, locked ? "🔓 بازکردن چت" : "🔒 قفل چت"),
      el("button", {
        class: "btn btn-sm", type: "button",
        onclick: () => act("slow", { value: slowSeconds === 5 ? 0 : 5 }),
      }, slowSeconds ? `🐢 حالت آهسته: ${slowSeconds} ثانیه` : "🐢 حالت آهسته"),
      el("button", { class: "btn btn-sm", type: "button", onclick: () => showMembers() }, "👥 اعضا و تأیید"),
      el("button", {
        class: "btn btn-sm btn-danger", type: "button",
        onclick: async () => {
          if (!confirm("کلاس برای همهٔ دانش‌آموزان تمام شود؟")) return;
          await act("end", {});
        },
      }, "پایان کلاس"));
  }

  /* ───────────── اقدام‌ها ───────────── */

  async function act(action, extra = {}) {
    const payload = { t: "act", action, ...extra };
    if (ws && ws.readyState === 1) {
      ws.send(JSON.stringify(payload));
      return;
    }
    try {
      await api(`/api/class/${classId}/act`, { method: "POST", body: { t: token, ...payload } });
    } catch (err) {
      toast(err.message, "error");
    }
  }

  async function send(text) {
    if (!ready) {
      toast("در حال اتصال به کلاس… یک لحظه صبر کنید.", "error");
      return;
    }
    const clean = String(text || "").trim().slice(0, 1000);
    if (!clean) return;
    if (Date.now() - lastSent < 1200) {
      toast("کمی صبر کنید…", "error");
      return;
    }
    lastSent = Date.now();
    const reply = replyTo?.id || undefined;
    replyTo = null;
    drawReply();

    if (ws && ws.readyState === 1) {
      ws.send(JSON.stringify({ t: "msg", text: clean, replyTo: reply }));
      return;
    }
    try {
      const res = await api(`/api/class/${classId}/send`, { method: "POST", body: { t: token, text: clean, replyTo: reply } });
      if (res?.message) addMessage(res.message);
    } catch (err) {
      toast(err.message, "error");
    }
  }

  /* ───────────── اعضا و تأیید ───────────── */

  async function showMembers() {
    const box = el("div", { class: "card" });
    wrap.append(box);
    box.replaceChildren(el("p", { class: "muted" }, "در حال بارگذاری اعضا…"));
    try {
      const data = await api(`/api/class/${classId}/members`);
      const pending = data.members.filter((m) => m.status === "pending");
      const approved = data.members.filter((m) => m.status === "approved");
      box.replaceChildren(
        el("div", { class: "card-head" }, el("h2", {}, "اعضای کلاس"), el("button", { class: "btn btn-sm btn-ghost", type: "button", onclick: () => box.remove() }, "بستن")),
        el("h3", {}, `در انتظار تأیید (${pending.length})`),
        pending.length
          ? el("ul", { class: "list" }, pending.map((m) => el("li", { class: "item" },
            el("div", { class: "grow" }, el("div", { class: "name" }, m.name)),
            el("div", { class: "btn-row" },
              el("button", { class: "btn btn-sm btn-primary", type: "button", onclick: () => decide(m.user_id, true, box) }, "تأیید"),
              el("button", { class: "btn btn-sm btn-danger", type: "button", onclick: () => decide(m.user_id, false, box) }, "رد")))))
          : el("p", { class: "muted" }, "درخواست تأیید جدیدی نیست."),
        el("h3", { style: "margin-block-start:12px" }, `تأییدشده‌ها (${approved.length})`),
        el("p", { class: "small muted" }, approved.map((m) => m.name).join("، ") || "هنوز کسی تأیید نشده است."));
    } catch (err) {
      box.replaceChildren(el("div", { class: "alert alert-error" }, err.message));
    }
  }

  async function decide(userId, approve, box) {
    try {
      await api(`/api/class/${classId}/members/${userId}/decide`, { method: "POST", body: { approve } });
      toast(approve ? "دانش‌آموز تأیید شد." : "درخواست رد شد.");
      box.remove();
      await showMembers();
    } catch (err) {
      toast(err.message, "error");
    }
  }

  /* ───────────── WebSocket ───────────── */

  function handle(payload) {
    switch (payload.t) {
      case "hello": {
        me = payload.you || me;
        locked = !!payload.state?.chatLocked;
        slowSeconds = Number(payload.state?.slowSeconds || 0);
        (payload.messages || []).forEach((m) => addMessage(m, { scroll: false }));
        const pinned = [...messages.values()].filter((m) => m.pinned).pop();
        if (pinned) showPinned(pinned);
        drawHands(payload.hands);
        drawPresence(payload.presence);
        updateLockUi();
        setNote(locked ? "چت توسط معلم قفل است." : "");
        log.scrollTop = log.scrollHeight;
        break;
      }
      case "msg":
      case "say":
        if (payload.m) addMessage(payload.m);
        break;
      case "pin": {
        patchMessage(payload.id, { pinned: !!payload.pinned });
        const latest = [...messages.values()].filter((m) => m.pinned && !m.deleted).pop();
        if (latest) showPinned(latest);
        else {
          pinBar.classList.add("hidden");
          pinBar.replaceChildren();
        }
        break;
      }
      case "del":
        patchMessage(payload.id, { deleted: true, text: "", replyTo: null });
        break;
      case "lock":
        locked = !!payload.on;
        setNote(locked ? "چت قفل شد؛ فقط معلم می‌نویسد." : "");
        updateLockUi();
        break;
      case "slow":
        slowSeconds = Number(payload.seconds || 0);
        if (slowSeconds) setNote(`حالت آهسته: هر ${slowSeconds} ثانیه یک پیام.`);
        else setNote("");
        drawManageBar();
        break;
      case "hands":
        drawHands(payload.list);
        break;
      case "presence":
        drawPresence(payload.list);
        break;
      case "notice":
        toast(payload.message || "پیام مدیر کلاس");
        break;
      case "muted":
        setNote("فعلاً نمی‌توانید بنویسید.", "warn");
        input.disabled = true;
        break;
      case "kicked":
        setNote("معلم شما را از کلاس بیرون کرد.", "error");
        cleanup();
        break;
      case "ended":
        setNote(payload.reason || "کلاس تمام شد.", "warn");
        finish("کلاس تمام شد.");
        break;
      case "error":
        toast(payload.message || "نشد", "error");
        break;
      default:
        break;
    }
  }

  function drawPresence(list) {
    const names = (list || []).map((p) => p.name).filter(Boolean);
    presence.textContent = names.length ? `${names.length} نفر حاضر: ${names.slice(0, 6).join("، ")}` : "";
  }

  function connect() {
    const proto = location.protocol === "https:" ? "wss:" : "ws:";
    const url = `${proto}//${location.host}/api/class/${classId}/socket?t=${encodeURIComponent(token)}`;
    let opened = false;
    try {
      ws = new WebSocket(url);
    } catch {
      startPolling();
      return;
    }
    const guard = setTimeout(() => {
      if (!opened) {
        try {
          ws.close();
        } catch { /* نادیده */ }
        startPolling();
      }
    }, 8000);

    ws.addEventListener("open", () => {
      opened = true;
      clearTimeout(guard);
      setStatus("متصل", true);
      stopPolling();
    });
    ws.addEventListener("message", (event) => {
      let payload;
      try {
        payload = JSON.parse(event.data);
      } catch {
        return;
      }
      handle(payload);
    });
    ws.addEventListener("close", () => {
      clearTimeout(guard);
      if (closed) return;
      setStatus("قطع شد — حالت پشتیبان", false);
      startPolling();
    });
    ws.addEventListener("error", () => {
      if (!opened) startPolling();
    });
  }

  /* ───────────── پشتیبان HTTP ───────────── */

  function startPolling() {
    if (closed || pollTimer) return;
    setStatus("حالت پشتیبان (هر ۳۰ ثانیه)", false);
    const run = async () => {
      try {
        const data = await api(`/api/class/${classId}/poll?t=${encodeURIComponent(token)}&cursor=${cursor}`);
        (data.messages || []).forEach((m) => addMessage(m));
        drawHands(data.hands);
        drawPresence(data.presence);
        if (data.state?.ended) {
          setNote("کلاس تمام شد.", "warn");
          finish("کلاس تمام شد.");
          return;
        }
        locked = !!data.state?.chatLocked;
        slowSeconds = Number(data.state?.slowSeconds || 0);
        updateLockUi();
      } catch (err) {
        if (err.status === 401 || err.status === 403) finish("دسترسی به کلاس تمام شد.");
      }
    };
    run();
    pollTimer = setInterval(run, POLL_MS);
  }

  function stopPolling() {
    if (pollTimer) clearInterval(pollTimer);
    pollTimer = null;
  }

  function cleanup() {
    closed = true;
    stopPolling();
    if (ws) {
      try {
        ws.close();
      } catch { /* نادیده */ }
      ws = null;
    }
  }

  function finish(message) {
    cleanup();
    composer.classList.add("hidden");
    manageBar.classList.add("hidden");
    handsBar.classList.add("hidden");
    const box = el("div", { class: "card center" },
      el("p", { class: "muted" }, message),
      el("button", { class: "btn btn-primary", type: "button", onclick: () => exit() }, "بازگشت به پنل"));
    wrap.append(box);
  }

  function exit() {
    cleanup();
    wrap.remove();
    if (typeof onExit === "function") onExit();
  }

  /* ───────────── راه‌اندازی ───────────── */

  function tickTimer() {
    if (closed) return;
    if (!endsAt) {
      timer.textContent = "…";
      return;
    }
    const left = endsAt - Date.now();
    timer.textContent = left > 0 ? `مانده: ${remaining(left)}` : "پایان زمان";
    timer.className = `badge ${left > 0 && left < 120_000 ? "badge-warn" : ""}`;
  }
  const timerId = setInterval(tickTimer, 1000);

  composer.addEventListener("submit", (event) => {
    event.preventDefault();
    const text = input.value;
    input.value = "";
    send(text);
  });

  handBtn.addEventListener("click", () => {
    if (ws && ws.readyState === 1) ws.send(JSON.stringify({ t: "hand" }));
    else toast("در حالت پشتیبان، دست‌بلند کردن در دسترس نیست.", "error");
  });

  async function start() {
    ready = false;
    input.disabled = true;
    sendBtn.disabled = true;
    handBtn.disabled = true;
    log.replaceChildren(el("p", { class: "muted center" }, "در حال ورود به کلاس…"));
    let data;
    try {
      data = await api(`/api/class/${classId}/enter`, { method: "POST", body: {} });
    } catch (err) {
      log.replaceChildren(el("div", { class: "alert alert-error" }, err.message));
      return;
    }
    if (data.waiting) {
      log.replaceChildren();
      composer.classList.add("hidden");
      manageBar.classList.add("hidden");
      setStatus("در انتظار شروع", false);
      const waitCard = el("div", { class: "center" },
        el("p", { class: "muted" }, data.message || "معلم هنوز کلاس را شروع نکرده است."),
        el("button", { class: "btn btn-sm", type: "button", onclick: async () => { waitCard.remove(); composer.classList.remove("hidden"); await start(); } }, "بررسی دوباره"));
      wrap.append(waitCard);
      return;
    }

    token = data.token;
    ready = true;
    input.disabled = false;
    sendBtn.disabled = false;
    handBtn.disabled = false;
    endsAt = Number(data.endsAt || 0);
    if (data.className) head.querySelector("h2").textContent = data.className;
    log.replaceChildren();
    composer.classList.remove("hidden");
    if (canManage) {
      manageBar.replaceChildren();
      card.insertBefore(manageBar, pinBar);
      drawManageBar();
    }
    tickTimer();
    connect();
  }

  start();

  return {
    node: wrap,
    destroy() {
      clearInterval(timerId);
      cleanup();
      wrap.remove();
    },
    get token() {
      return token;
    },
  };
}
