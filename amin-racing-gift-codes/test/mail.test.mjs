// End-to-end test of e-mail codes through the Worker's own SMTP client (src/mail.js).
// Runs a fake SMTP server on 127.0.0.1:2525; the Worker must be started with
//   SMTP_HOST=127.0.0.1 SMTP_PORT=2525 SMTP_TLS=off SMTP_USER=bot@example.com SMTP_PASS="abcd efgh ijkl mnop"
// (in .dev.vars). Checks: admin test mail, password reset by e-mail code, e-mail verification,
// and a clear error when the app password is rejected.
import net from 'node:net';

const BASE = process.env.BASE || 'http://127.0.0.1:8787';
const PW = process.env.ADMIN_PASSWORD || 'local-test-password-123';
const run = Date.now().toString(36);
let pass = 0, fail = 0;
const check = (c, name, extra) => { if (c) { pass++; console.log('  ✓ ' + name); } else { fail++; console.log('  ✗ ' + name, extra === undefined ? '' : JSON.stringify(extra).slice(0, 400)); } };

// ---- fake SMTP server
const inbox = []; let rejectAuth = false;
const server = net.createServer((s) => {
  s.setEncoding('utf8');
  let buf = ''; let state = 'cmd'; let data = ''; let authStep = 0; let user = ''; let from = ''; const rcpt = [];
  const say = (l) => s.write(l + '\r\n');
  say('220 fake.smtp ESMTP ready');
  s.on('data', (chunk) => {
    buf += chunk;
    for (;;) {
      if (state === 'data') {
        const end = buf.indexOf('\r\n.\r\n');
        if (end < 0) return;
        data = buf.slice(0, end); buf = buf.slice(end + 5); state = 'cmd';
        inbox.push({ user, from, rcpt: [...rcpt], data });
        say('250 2.0.0 OK queued');
        continue;
      }
      const i = buf.indexOf('\r\n'); if (i < 0) return;
      const line = buf.slice(0, i); buf = buf.slice(i + 2);
      if (authStep === 1) { user = Buffer.from(line, 'base64').toString(); authStep = 2; say('334 UGFzc3dvcmQ6'); continue; }
      if (authStep === 2) {
        const pw = Buffer.from(line, 'base64').toString(); authStep = 0;
        if (rejectAuth || user !== 'bot@example.com' || pw !== 'abcdefghijklmnop') say('535 5.7.8 Username and Password not accepted');
        else say('235 2.7.0 Accepted');
        continue;
      }
      const cmd = line.toUpperCase();
      if (cmd.startsWith('EHLO')) { s.write('250-fake.smtp\r\n250-AUTH LOGIN PLAIN\r\n250 8BITMIME\r\n'); }
      else if (cmd === 'AUTH LOGIN') { authStep = 1; say('334 VXNlcm5hbWU6'); }
      else if (cmd.startsWith('MAIL FROM:')) { from = line.slice(10).replace(/[<>]/g, ''); rcpt.length = 0; say('250 OK'); }
      else if (cmd.startsWith('RCPT TO:')) { rcpt.push(line.slice(8).replace(/[<>]/g, '')); say('250 OK'); }
      else if (cmd === 'DATA') { state = 'data'; say('354 Go ahead'); }
      else if (cmd === 'QUIT') { say('221 Bye'); s.end(); }
      else say('500 unknown');
    }
  });
  s.on('error', () => {});
});
await new Promise((r) => server.listen(2525, '127.0.0.1', r));

// decode one received message: headers + base64 UTF-8 body
function parse(m) {
  const [head, ...rest] = m.data.split('\r\n\r\n');
  const h = {}; for (const l of head.split('\r\n')) { const k = l.indexOf(':'); h[l.slice(0, k).toLowerCase()] = l.slice(k + 1).trim(); }
  const dec = (v) => v.replace(/=\?UTF-8\?B\?([^?]+)\?=/g, (_, b) => Buffer.from(b, 'base64').toString());
  return { ...m, headers: h, subject: dec(h.subject || ''), fromHeader: dec(h.from || ''), body: Buffer.from(rest.join('\r\n\r\n').replace(/\s+/g, ''), 'base64').toString() };
}
const waitMail = async (n) => { for (let i = 0; i < 100 && inbox.length < n; i++) await new Promise((r) => setTimeout(r, 100)); return inbox[n - 1] ? parse(inbox[n - 1]) : null; };

const ip = () => '10.9.' + Math.floor(Math.random() * 250) + '.' + Math.floor(Math.random() * 250);
let cookie = '';
async function req(method, path, body, headers = {}) {
  const h = { 'cf-connecting-ip': ip(), ...headers };
  if (body !== undefined) h['content-type'] = 'application/json';
  const r = await fetch(BASE + path, { method, headers: h, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await r.text(); let j; try { j = JSON.parse(text); } catch { j = text; }
  return { status: r.status, j, sc: r.headers.get('set-cookie') };
}
const admin = (m, p, b) => req(m, '/admin/api' + p, b, { cookie, 'x-admin-request': '1' });

try {
  console.log('admin: e-mail status + test mail');
  const login = await req('POST', '/admin/api/login', { password: PW }); cookie = (login.sc || '').split(';')[0];
  check(login.status === 200, 'admin login');
  const ov = (await admin('GET', '/overview')).j.overview;
  check(ov.email === true && ov.mailProvider === 'smtp' && ov.mailFrom === 'bot@example.com', 'overview: e-mail on via SMTP', ov);
  check((await admin('POST', '/mail/test', { to: 'nope' })).status === 400, 'test mail needs a valid address');
  const t = await admin('POST', '/mail/test', { to: 'Amin.Test@Example.com' });
  check(t.status === 200 && t.j.ok === true && t.j.provider === 'smtp', 'test mail accepted', t.j);
  const m1 = await waitMail(1);
  check(m1 && m1.user === 'bot@example.com', 'logged in with the address and the app password (spaces removed)');
  check(m1 && m1.from === 'bot@example.com' && m1.rcpt[0] === 'amin.test@example.com', 'envelope from/to', m1 && { from: m1.from, rcpt: m1.rcpt });
  check(m1 && m1.subject.includes('ایمیل آزمایشی') && m1.fromHeader.includes('AMIN RACING 3D'), 'Persian subject + sender name decode', m1 && { s: m1.subject, f: m1.fromHeader });
  check(m1 && m1.body.includes('درست کار می‌کند') && m1.headers['message-id'] && m1.headers.date, 'UTF-8 body, Message-ID, Date', m1 && m1.body.slice(0, 80));

  console.log('player: verify e-mail + reset password by code');
  const dev = await req('POST', '/v1/register', { app: 'com.amin.racing3d', versionCode: 9 });
  const auth = 'Bearer ' + dev.j.playerId + '.' + dev.j.token;
  const as = (m, p, b) => req(m, p, b, { authorization: auth, 'x-app-version': '9' });
  const email = `mail.${run}@example.com`; const user = ('m_' + run).slice(0, 20);
  const reg = await as('POST', '/v1/account/register', { username: user, name: 'تست', email, password: 'pass-' + run });
  check(reg.status === 200 && reg.j.emailEnabled === true, 'register reports e-mail enabled', reg.j);
  check((await as('POST', '/v1/account/email/send', { email: 'other@example.com' })).j.error === 'EMAIL_MISMATCH', 'verification only to the account address');
  check((await as('POST', '/v1/account/email/send', { email })).status === 200, 'verification code sent');
  const m2 = await waitMail(2);
  const vcode = m2 && (/(\d{6})/.exec(m2.body) || [])[1];
  check(m2 && m2.rcpt[0] === email && !!vcode, 'verification mail arrives with a 6-digit code', m2 && m2.body.slice(0, 120));
  check((await as('POST', '/v1/account/email/verify', { code: '000000' === vcode ? '111111' : '000000' })).j.error === 'BAD_CODE', 'wrong code refused');
  check((await as('POST', '/v1/account/email/verify', { code: vcode })).status === 200, 'right code verifies');
  check((await as('GET', '/v1/account/me')).j.profile.emailVerified === true, 'profile shows e-mail verified');

  check((await req('POST', '/v1/account/recover', { email: 'nobody.' + run + '@example.com' })).status === 200, 'recover: same answer for unknown address');
  await new Promise((r) => setTimeout(r, 500));
  check(inbox.length === 2, 'no mail for an unknown address');
  check((await req('POST', '/v1/account/recover', { email: email.toUpperCase() })).status === 200, 'recover for the real address');
  const m3 = await waitMail(3);
  const rcode = m3 && (/(\d{6})/.exec(m3.body) || [])[1];
  check(m3 && m3.subject.includes('بازیابی') && m3.body.includes(user) && !!rcode, 'reset mail names the account and has a code', m3 && m3.body.slice(0, 120));
  check((await req('POST', '/v1/account/reset', { email, code: rcode, password: 'new-pass-' + run })).status === 200, 'reset with the code');
  check((await req('POST', '/v1/account/login', { login: user, password: 'pass-' + run })).j.error === 'BAD_LOGIN', 'old password no longer works');
  check((await req('POST', '/v1/account/login', { login: user, password: 'new-pass-' + run })).status === 200, 'new password works');
  check((await req('POST', '/v1/account/reset', { email, code: rcode, password: 'again-' + run })).j.error === 'BAD_CODE', 'a code works only once');

  console.log('wrong app password');
  rejectAuth = true;
  const bad = await admin('POST', '/mail/test', { to: 'amin@example.com' });
  check(bad.status === 200 && bad.j.ok === false && /535/.test(bad.j.error || ''), 'rejected login is reported to the admin (535)', bad.j);
  rejectAuth = false;
} finally {
  server.close();
}
console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
