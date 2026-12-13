// Validate GitHub Actions secrets without printing their values.
const fs = require('node:fs');
function fail(message) { console.error(`::error::${message}`); process.exit(1); }
const account = process.env.CF_ACCOUNT_ID || '';
const token = process.env.CF_API_TOKEN || '';
if (!/^[a-fA-F0-9]{32}$/.test(account)) fail('Set CF_ACCOUNT_ID to the 32-character Cloudflare account ID.');
if (!/^[A-Za-z0-9_-]{20,}$/.test(token)) fail('Set CF_API_TOKEN to the Cloudflare API token.');
if ((process.env.SETUP_KEY || '').length < 24 || /[\r\n]/.test(process.env.SETUP_KEY)) fail('Set FANOTECH_SETUP_KEY to a unique random value of at least 24 characters.');
console.log('::add-mask::' + token);
console.log('::add-mask::' + account);
fs.appendFileSync(process.env.GITHUB_ENV, `CLOUDFLARE_ACCOUNT_ID=${account}\nCLOUDFLARE_API_TOKEN=${token}\n`);
