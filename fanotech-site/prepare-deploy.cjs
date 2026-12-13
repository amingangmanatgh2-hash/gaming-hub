// GitHub secrets can be individual values or KEY=value lines in SEC.
// Treat all of them as data, never execute them or print their contents.
const fs = require('node:fs');
function fail(message) { console.error(`::error::${message}`); process.exit(1); }
const rawAccount = process.env.CF_ACCOUNT_ID || '';
const rawToken = process.env.CF_API_TOKEN || '';
const rawSec = process.env.SEC || '';
const fields = {};
for (const text of [rawSec, rawAccount, rawToken]) {
  for (const line of text.replace(/\\n/g, '\n').split(/\r?\n/)) {
    const match = /^\s*(?:export\s+)?(CF_ACCOUNT_ID|CF_API_TOKEN)\s*=\s*(.*?)\s*$/.exec(line);
    if (!match) continue;
    let value = match[2];
    if ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith("'") && value.endsWith("'"))) value = value.slice(1, -1);
    if (fields[match[1]] && fields[match[1]] !== value) fail(`Conflicting values for ${match[1]} in GitHub secrets.`);
    fields[match[1]] = value;
  }
}
function direct(raw) { const text=raw.trim(); return /^[A-Za-z0-9_-]+$/.test(text) ? text : ''; }
const account = fields.CF_ACCOUNT_ID || direct(rawAccount);
const token = fields.CF_API_TOKEN || direct(rawToken);
if (!/^[a-fA-F0-9]{32}$/.test(account)) {
  fail(`Cloudflare account ID unavailable or invalid. Secret CF_ACCOUNT_ID is ${rawAccount ? 'present' : 'absent'}; SEC is ${rawSec ? 'present' : 'absent'}.`);
}
if (!/^[A-Za-z0-9_-]{20,}$/.test(token)) {
  fail(`Cloudflare API token unavailable or invalid. Secret CF_API_TOKEN is ${rawToken ? 'present' : 'absent'}; SEC is ${rawSec ? 'present' : 'absent'}.`);
}
const setup = process.env.SETUP_KEY || '';
if (setup && (setup.length < 24 || /[\r\n]/.test(setup))) fail('FANOTECH_SETUP_KEY must be a single line of at least 24 characters.');
if (!setup) console.log('::warning::FANOTECH_SETUP_KEY is not configured. The site can deploy, but initial admin setup will remain locked.');
console.log('::add-mask::' + token);
console.log('::add-mask::' + account);
fs.appendFileSync(process.env.GITHUB_ENV, `CLOUDFLARE_ACCOUNT_ID=${account}\nCLOUDFLARE_API_TOKEN=${token}\nSETUP_AVAILABLE=${setup ? 'true' : 'false'}\n`);
