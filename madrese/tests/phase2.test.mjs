/**
 * فاز ۲ — برنامه، زنگ‌ها، کلاس زنده، دسترسی‌ها.
 * روی Wrangler محلی با D1 و Durable Object واقعی و WebSocket واقعی اجرا می‌شود.
 */
import { after, before, describe, it } from "node:test";
import assert from "node:assert/strict";
import WebSocket from "ws";
import { ADMIN, BASE, PORT, client, startServer } from "./harness.mjs";

let server;
let admin; // مدیر کل
let school;
let manager; // مدیر مدرسه
let teacher; // معلم ریاضی
let teacher2; // معلم علوم (بدون زنگ)
let teacher3; // معلم با مجوز موقت
let cls;
let subject;
let studentClient;
let studentId;

const TEHRAN_OFFSET_MIN = 210;
/** فاصلهٔ لازم بین دو پیام یک کاربر (ضد اسپم سرور) */
const pause = (ms = 1400) => new Promise((resolve) => setTimeout(resolve, ms));

function tehranNow() {
  const shifted = new Date(Date.now() + TEHRAN_OFFSET_MIN * 60000);
  const day = (shifted.getUTCDay() + 1) % 7;
  const minutes = shifted.getUTCHours() * 60 + shifted.getUTCMinutes();
  return { day, minutes };
}

function hhmm(minutes) {
  const total = ((minutes % 1440) + 1440) % 1440;
  return `${String(Math.floor(total / 60)).padStart(2, "0")}:${String(total % 60).padStart(2, "0")}`;
}

async function makeStaff(role, username, name) {
  const creator = role === "manager" ? admin : manager.client;
  const path = role === "manager" ? "/api/admin/managers" : "/api/mgr/teachers";
  const res = await creator.post(path, {
    ...(role === "manager" ? { schoolId: school.id } : {}),
    name,
    mobile: `0912${Math.floor(1000000 + Math.random() * 8999999)}`,
    username,
    email: `${username}@example.com`,
  });
  assert.equal(res.status, 201, JSON.stringify(res.data));
  const c = client();
  const act = await c.post("/api/auth/activate", {
    code: res.data.activation.code,
    password: "Passw0rd1",
  });
  assert.equal(act.status, 200, JSON.stringify(act.data));
  return { client: c, user: act.data.user, id: act.data.user.id };
}

function connectWs(socketPath, token) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`ws://127.0.0.1:${PORT}${socketPath}?t=${encodeURIComponent(token)}`);
    const messages = [];
    const waiters = [];
    ws.on("message", (raw) => {
      const msg = JSON.parse(raw.toString());
      messages.push(msg);
      for (let i = waiters.length - 1; i >= 0; i--) {
        if (waiters[i].match(msg)) {
          waiters[i].resolve(msg);
          waiters.splice(i, 1);
        }
      }
    });
    ws.on("error", reject);
    ws.on("open", () => resolve({ ws, messages, wait }));
    function wait(match, timeout = 4000) {
      return new Promise((res, rej) => {
        const found = messages.find(match);
        if (found) return res(found);
        const timer = setTimeout(
          () => rej(new Error(`پیام مورد انتظار نرسید؛ دریافتی: ${JSON.stringify(messages).slice(0, 4000)}`)),
          timeout,
        );
        waiters.push({
          match,
          resolve: (m) => {
            clearTimeout(timer);
            res(m);
          },
        });
      });
    }
  });
}

async function setupSchool() {
  admin = client();
  const setup = await admin.post("/api/setup", { ...ADMIN });
  assert.equal(setup.status, 200, JSON.stringify(setup.data));

  school = (await admin.post("/api/admin/schools", { name: "دبیرستان آزمون", code: "test" })).data.school;
  manager = await makeStaff("manager", "mgr", "مدیر آزمون");
  teacher = await makeStaff("teacher", "teacher1", "معلم ریاضی");
  teacher2 = await makeStaff("teacher", "teacher2", "معلم علوم");
  teacher3 = await makeStaff("teacher", "teacher3", "معلم کمکی");

  subject = (await manager.client.post("/api/mgr/subjects", { name: "ریاضی" })).data.subject;
  cls = (await manager.client.post("/api/mgr/classes", { grade: 7, name: "هفتم الف" })).data.class;

  const now = tehranNow();
  const periods = [
    { start: hhmm(Math.max(0, now.minutes - 30)), end: hhmm(Math.min(1439, now.minutes + 30)) },
  ];
  const saved = await manager.client.request("PUT", "/api/mgr/periods", { periods });
  assert.equal(saved.status, 200, JSON.stringify(saved.data));

  const slot = await manager.client.post("/api/mgr/timetable", {
    classId: cls.id,
    day: now.day,
    periodIdx: 1,
    subjectId: subject.id,
    teacherId: teacher.id,
  });
  assert.equal(slot.status, 200, JSON.stringify(slot.data));
}

before(async () => {
  server = await startServer();
  await setupSchool();
});

after(() => server?.stop());

describe("برنامه و زنگ‌ها", () => {
  it("مدیر کلاس، درس و زنگ می‌سازد و برنامه ذخیره می‌شود", async () => {
    const classes = await manager.client.get("/api/mgr/classes");
    assert.equal(classes.data.classes.length, 1);
    assert.equal(classes.data.classes[0].code.length, 6);

    const timetable = await manager.client.get(`/api/mgr/timetable?classId=${cls.id}`);
    assert.equal(timetable.data.entries.length, 1);
    assert.equal(timetable.data.entries[0].teacher_name, "معلم ریاضی");
  });

  it("تعارض معلم در یک زنگ رد می‌شود", async () => {
    const other = (await manager.client.post("/api/mgr/classes", { grade: 8, name: "هشتم الف" })).data.class;
    const now = tehranNow();
    const res = await manager.client.post("/api/mgr/timetable", {
      classId: other.id,
      day: now.day,
      periodIdx: 1,
      subjectId: subject.id,
      teacherId: teacher.id,
    });
    assert.equal(res.status, 409);
    assert.equal(res.data.error.code, "teacher_clash");
  });

  it("معلم برنامهٔ امروز خودش را می‌بیند", async () => {
    const res = await teacher.client.get("/api/teacher/schedule");
    assert.equal(res.status, 200);
    assert.equal(res.data.today.slots.length, 1);
    assert.equal(res.data.today.slots[0].className, "هفتم الف");
  });
});

describe("کنترل ورود معلم به کلاس", () => {
  it("معلم بدون زنگ اجازهٔ ورود ندارد", async () => {
    const res = await teacher2.client.post(`/api/class/${cls.id}/enter`, {});
    assert.equal(res.status, 403);
    assert.match(res.data.error.message, /زنگ/);
  });

  it("معلم در زنگ خودش اجازهٔ ورود دارد و توکن می‌گیرد", async () => {
    const res = await teacher.client.post(`/api/class/${cls.id}/enter`, {});
    assert.equal(res.status, 200, JSON.stringify(res.data));
    assert.ok(res.data.token);
    assert.equal(res.data.accessBase, "timetable");
  });

  it("مدیر مدرسه همیشه می‌تواند وارد شود", async () => {
    const res = await manager.client.post(`/api/class/${cls.id}/enter`, {});
    assert.equal(res.status, 200);
    assert.equal(res.data.accessBase, "manager");
  });

  it("با مجوز موقت مدیر، معلم دیگر هم می‌تواند وارد شود", async () => {
    const now = tehranNow();
    const other = (await manager.client.post("/api/mgr/classes", { grade: 9, name: "نهم الف" })).data.class;
    const denied = await teacher3.client.post(`/api/class/${other.id}/enter`, {});
    assert.equal(denied.status, 403);

    const grant = await manager.client.post("/api/mgr/grants", {
      teacherId: teacher3.id,
      classId: other.id,
      minutes: 30,
      reason: "جبران غیبت",
    });
    assert.equal(grant.status, 200);

    const allowed = await teacher3.client.post(`/api/class/${other.id}/enter`, {});
    assert.equal(allowed.status, 200, JSON.stringify(allowed.data));
    assert.equal(allowed.data.accessBase, "grant");
    void now;
  });

  it("توکن جعلی رد می‌شود", async () => {
    const res = await fetch(`${BASE}/api/class/${cls.id}/state?t=forged.token`);
    assert.equal(res.status, 403);
  });
});

describe("کلاس زنده با WebSocket", () => {
  it("معلم پیام می‌فرستد و دانش‌آموز تأییدشده آن را می‌گیرد", async () => {
    // دانش‌آموز با کد کلاس وارد می‌شود و در انتظار تأیید است
    studentClient = client();
    const join = await studentClient.post("/api/join", { classCode: cls.code, name: "سارا احمدی" });
    assert.equal(join.status, 200, JSON.stringify(join.data));
    assert.equal(join.data.status, "pending");
    studentId = join.data.user.id;

    const pending = await studentClient.get("/api/student/state");
    assert.equal(pending.data.classes[0].status, "pending");

    const blocked = await studentClient.post(`/api/class/${cls.id}/enter`, {});
    assert.equal(blocked.status, 403);
    assert.match(blocked.data.error.message, /تأیید/);

    // معلم تأیید می‌کند
    const approve = await teacher.client.post(`/api/class/${cls.id}/members/${studentId}/decide`, { approve: true });
    assert.equal(approve.status, 200);

    const joinedStudent = await studentClient.get("/api/student/state");
    assert.equal(joinedStudent.data.classes[0].status, "approved");

    // معلم وارد کلاس می‌شود
    const enterTeacher = await teacher.client.post(`/api/class/${cls.id}/enter`, {});
    const teacherWs = await connectWs(enterTeacher.data.socketPath, enterTeacher.data.token);
    await teacherWs.wait((m) => m.t === "hello");

    const enterStudent = await studentClient.post(`/api/class/${cls.id}/enter`, {});
    assert.equal(enterStudent.status, 200, JSON.stringify(enterStudent.data));
    const studentWs = await connectWs(enterStudent.data.socketPath, enterStudent.data.token);
    await studentWs.wait((m) => m.t === "hello");

    teacherWs.ws.send(JSON.stringify({ t: "msg", text: "سلام، خوش آمدید" }));
    const got = await studentWs.wait((m) => m.t === "msg" && m.m.text === "سلام، خوش آمدید");
    assert.equal(got.m.role, "teacher");

    studentWs.ws.send(JSON.stringify({ t: "msg", text: "ممنون استاد" }));
    const back = await teacherWs.wait((m) => m.t === "msg" && m.m.text === "ممنون استاد");
    assert.equal(back.m.role, "student");

    teacherWs.ws.close();
    studentWs.ws.close();
  });

  it("قفل چت، ارسال دانش‌آموز را می‌بندد", async () => {
    const enterTeacher = await teacher.client.post(`/api/class/${cls.id}/enter`, {});
    const teacherWs = await connectWs(enterTeacher.data.socketPath, enterTeacher.data.token);
    await teacherWs.wait((m) => m.t === "hello");

    teacherWs.ws.send(JSON.stringify({ t: "act", action: "lock", value: true }));
    await teacherWs.wait((m) => m.t === "lock" && m.on === true);

    const enterStudent = await studentClient.post(`/api/class/${cls.id}/enter`, {});
    const studentWs = await connectWs(enterStudent.data.socketPath, enterStudent.data.token);
    await studentWs.wait((m) => m.t === "hello");

    studentWs.ws.send(JSON.stringify({ t: "msg", text: "آیا کسی هست؟" }));
    const err = await studentWs.wait((m) => m.t === "error");
    assert.match(err.message, /قفل/);

    // معلم همچنان می‌تواند بنویسد (با فاصلهٔ ضد اسپم)
    await pause();
    teacherWs.ws.send(JSON.stringify({ t: "msg", text: "چت قفل است، سؤال‌ها را در پایان بپرسید" }));
    await studentWs.wait((m) => m.t === "msg" && m.m.role === "teacher");

    teacherWs.ws.send(JSON.stringify({ t: "act", action: "lock", value: false }));
    await teacherWs.wait((m) => m.t === "lock" && m.on === false);
    teacherWs.ws.close();
    studentWs.ws.close();
  });

  it("پاسخ، پین، حذف و بالا بردن دست کار می‌کند", async () => {
    const enterTeacher = await teacher.client.post(`/api/class/${cls.id}/enter`, {});
    const teacherWs = await connectWs(enterTeacher.data.socketPath, enterTeacher.data.token);
    const hello = await teacherWs.wait((m) => m.t === "hello");
    const firstId = hello.messages[0]?.id;
    assert.ok(firstId, "تاریخچهٔ پیام‌ها باید برگردد");

    const enterStudent = await studentClient.post(`/api/class/${cls.id}/enter`, {});
    const studentWs = await connectWs(enterStudent.data.socketPath, enterStudent.data.token);
    await studentWs.wait((m) => m.t === "hello");

    // پاسخ به پیام
    studentWs.ws.send(JSON.stringify({ t: "msg", text: "پاسخ من", replyTo: firstId }));
    const reply = await teacherWs.wait((m) => m.t === "msg" && m.m.text === "پاسخ من");
    assert.equal(reply.m.replyTo.id, firstId);

    // پین
    teacherWs.ws.send(JSON.stringify({ t: "act", action: "pin", id: firstId }));
    const pinned = await studentWs.wait((m) => m.t === "pin" && m.id === firstId);
    assert.equal(pinned.pinned, true);

    // بالا بردن دست
    studentWs.ws.send(JSON.stringify({ t: "hand" }));
    const hands = await teacherWs.wait((m) => m.t === "hands" && m.list.length > 0);
    assert.equal(hands.list[0].name, "سارا احمدی");

    // حذف پیام
    teacherWs.ws.send(JSON.stringify({ t: "act", action: "del", id: firstId }));
    await studentWs.wait((m) => m.t === "del" && m.id === firstId);

    // حالت آهسته
    teacherWs.ws.send(JSON.stringify({ t: "act", action: "slow", value: 5 }));
    await teacherWs.wait((m) => m.t === "slow" && m.seconds === 5);

    teacherWs.ws.close();
    studentWs.ws.close();
  });

  it("اقدام مدیریتی از سوی دانش‌آموز رد می‌شود", async () => {
    const enterStudent = await studentClient.post(`/api/class/${cls.id}/enter`, {});
    const studentWs = await connectWs(enterStudent.data.socketPath, enterStudent.data.token);
    await studentWs.wait((m) => m.t === "hello");
    studentWs.ws.send(JSON.stringify({ t: "act", action: "lock", value: true }));
    const err = await studentWs.wait((m) => m.t === "error");
    assert.match(err.message, /معلم و مدیر/);
    studentWs.ws.close();
  });
});

describe("جایگزین HTTP (شبکهٔ ضعیف)", () => {
  it("polling پیام‌ها و وضعیت اتاق را برمی‌گرداند و پیام می‌فرستد", async () => {
    const enter = await studentClient.post(`/api/class/${cls.id}/enter`, {});
    const token = encodeURIComponent(enter.data.token);

    const state = await fetch(`${BASE}/api/class/${cls.id}/state?t=${token}`);
    assert.equal(state.status, 200);
    const stateData = await state.json();
    assert.ok(stateData.ok);
    assert.ok(Array.isArray(stateData.messages));

    const cursor = stateData.messages.at(-1)?.id || 0;
    const sent = await studentClient.post(`/api/class/${cls.id}/send`, { t: enter.data.token, text: "پیام از مسیر پشتیبان" });
    // حالت آهستهٔ فعال از تست قبل ممکن است ۴۲۹ بدهد؛ هر دو پاسخ قابل قبول است
    assert.ok([200, 429].includes(sent.status), `کد غیرمنتظره: ${sent.status}`);

    const poll = await fetch(`${BASE}/api/class/${cls.id}/poll?t=${token}&cursor=0`);
    assert.equal(poll.status, 200);
    const pollData = await poll.json();
    assert.ok(pollData.messages.length >= 1);
    assert.ok(pollData.state.endsAt > Date.now());
    void cursor;
  });

  it("دانش‌آموز به پنل مدیریت دسترسی ندارد", async () => {
    assert.equal((await studentClient.get("/api/mgr/teachers")).status, 403);
    assert.equal((await studentClient.get("/api/admin/overview")).status, 403);
  });
});

describe("پایان کلاس", () => {
  it("معلم کلاس را می‌بندد و اتصال‌ها بسته می‌شوند", async () => {
    const enterTeacher = await teacher.client.post(`/api/class/${cls.id}/enter`, {});
    const teacherWs = await connectWs(enterTeacher.data.socketPath, enterTeacher.data.token);
    await teacherWs.wait((m) => m.t === "hello");

    const enterStudent = await studentClient.post(`/api/class/${cls.id}/enter`, {});
    const studentWs = await connectWs(enterStudent.data.socketPath, enterStudent.data.token);
    await studentWs.wait((m) => m.t === "hello");

    const closed = new Promise((resolve) => studentWs.ws.on("close", resolve));
    teacherWs.ws.send(JSON.stringify({ t: "act", action: "end" }));
    await studentWs.wait((m) => m.t === "ended");
    await closed;

    const after = await studentClient.post(`/api/class/${cls.id}/enter`, {});
    assert.equal(after.data.waiting, true);
    teacherWs.ws.close();
  });
});
