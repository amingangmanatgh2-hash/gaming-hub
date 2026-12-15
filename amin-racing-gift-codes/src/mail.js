// E-mail for account verification / password reset codes. Two free options, no SDKs:
//
//  1. Gmail (or any SMTP server) — secrets SMTP_USER + SMTP_PASS. For Gmail: the full address and a
//     16-letter Google "app password" (Google account → Security → 2-Step Verification → App
//     passwords). Free, about 500 mails a day, works from any country. The sender is SMTP_USER.
//     The Worker talks SMTP itself over a TLS socket (cloudflare:sockets) to smtp.gmail.com:465.
//  2. Brevo HTTP API — secrets BREVO_API_KEY + MAIL_FROM (kept for anyone who already has it).
//
// SMTP_HOST / SMTP_PORT / SMTP_TLS ("on" | "off") are optional overrides; "off" exists only for the
// local test, which runs a fake SMTP server on 127.0.0.1.
import { connect } from 'cloudflare:sockets';

export const mailEnabled = (env) => !!((env.SMTP_USER && env.SMTP_PASS) || (env.BREVO_API_KEY && env.MAIL_FROM));

const enc = new TextEncoder();
const b64 = (s) => { const u = enc.encode(s); let o = ''; for (const x of u) o += String.fromCharCode(x); return btoa(o); };
const wrap76 = (s) => s.replace(/.{1,76}/g, '$&\r\n');
const cleanHeader = (s) => String(s).replace(/[\r\n]+/g, ' ');
const encWord = (s) => '=?UTF-8?B?' + b64(cleanHeader(s)) + '?=';
const validAddr = (a) => /^[^\s<>@,;:"]+@[^\s<>@,;:"]+\.[^\s<>@,;:"]+$/.test(a);

/** Builds an RFC 5322 plain-text UTF-8 message (base64 body, so no dot-stuffing problems). */
export function buildMessage({ from, fromName, to, subject, text, now = new Date(), id = crypto.randomUUID() }) {
  const domain = from.split('@')[1] || 'localhost';
  return [
    `From: ${encWord(fromName)} <${from}>`,
    `To: <${to}>`,
    `Subject: ${encWord(subject)}`,
    `Date: ${now.toUTCString().replace('GMT', '+0000')}`,
    `Message-ID: <${id}@${domain}>`,
    'MIME-Version: 1.0',
    'Content-Type: text/plain; charset=UTF-8',
    'Content-Transfer-Encoding: base64',
    '',
    wrap76(b64(String(text).replace(/\r?\n/g, '\r\n'))),
  ].join('\r\n');
}

/** Minimal SMTP client: EHLO, AUTH LOGIN, MAIL/RCPT/DATA, QUIT. Throws on any unexpected reply. */
export async function smtpSend(env, { to, subject, text, fromName = 'AMIN RACING 3D' }) {
  const host = env.SMTP_HOST || 'smtp.gmail.com';
  const port = Number(env.SMTP_PORT || 465);
  const tls = (env.SMTP_TLS || 'on') !== 'off';
  const from = String(env.SMTP_USER).trim();
  if (!validAddr(from) || !validAddr(to)) throw new Error('bad address');
  const sock = connect({ hostname: host, port }, { secureTransport: tls ? 'on' : 'off', allowHalfOpen: false });
  const reader = sock.readable.getReader();
  const writer = sock.writable.getWriter();
  const dec = new TextDecoder();
  let buf = '';
  // one complete reply = lines "ddd-..." ending with a "ddd ..." line
  async function reply(expect) {
    const deadline = Date.now() + 15000;
    for (;;) {
      const m = /(?:^|\r\n)(\d{3}) [^\r\n]*\r\n$/.exec(buf);
      if (m) {
        const code = Number(m[1]); const all = buf; buf = '';
        if (!expect.includes(code)) throw new Error(`SMTP ${code}: ${all.trim().slice(0, 200)}`);
        return all;
      }
      if (Date.now() > deadline) throw new Error('SMTP timeout');
      const { value, done } = await reader.read();
      if (done) throw new Error('SMTP connection closed: ' + buf.slice(0, 200));
      buf += dec.decode(value, { stream: true });
    }
  }
  const send = (line) => writer.write(enc.encode(line + '\r\n'));
  try {
    await reply([220]);
    await send('EHLO amin-racing-3d'); await reply([250]);
    await send('AUTH LOGIN'); await reply([334]);
    await send(b64(from)); await reply([334]);
    await send(b64(String(env.SMTP_PASS).replace(/\s+/g, ''))); await reply([235]);
    await send(`MAIL FROM:<${from}>`); await reply([250]);
    await send(`RCPT TO:<${to}>`); await reply([250, 251]);
    await send('DATA'); await reply([354]);
    await writer.write(enc.encode(buildMessage({ from, fromName, to, subject, text }) + '\r\n.\r\n')); await reply([250]);
    await send('QUIT'); await reply([221]).catch(() => {});
    return true;
  } finally {
    try { reader.releaseLock(); writer.releaseLock(); await sock.close(); } catch { /* already closed */ }
  }
}

export const mailProvider = (env) => (env.SMTP_USER && env.SMTP_PASS) ? 'smtp' : (env.BREVO_API_KEY && env.MAIL_FROM) ? 'brevo' : null;

/** Sends one plain-text mail with whichever provider is configured → { ok, provider, error }. */
export async function sendMailVerbose(env, to, subject, text) {
  const provider = mailProvider(env);
  if (provider === 'smtp') {
    try { await smtpSend(env, { to, subject, text }); return { ok: true, provider }; }
    catch (e) { const error = String((e && e.message) || e).slice(0, 300); console.log('smtp failed: ' + error); return { ok: false, provider, error }; }
  }
  if (provider === 'brevo') {
    try {
      const r = await fetch('https://api.brevo.com/v3/smtp/email', {
        method: 'POST',
        headers: { 'api-key': env.BREVO_API_KEY, 'content-type': 'application/json', accept: 'application/json' },
        body: JSON.stringify({ sender: { email: env.MAIL_FROM, name: 'AMIN RACING 3D' }, to: [{ email: to }], subject, textContent: text }),
      });
      return r.ok ? { ok: true, provider } : { ok: false, provider, error: 'Brevo HTTP ' + r.status + ': ' + (await r.text()).slice(0, 200) };
    } catch (e) { return { ok: false, provider, error: String(e && e.message).slice(0, 200) }; }
  }
  return { ok: false, provider: null, error: 'no e-mail provider configured' };
}

/** Same, but only true / false (used for player codes). */
export const sendMail = async (env, to, subject, text) => (await sendMailVerbose(env, to, subject, text)).ok;
