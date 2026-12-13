// SEC is parsed as data, never sourced as shell code.
const fs = require('node:fs');
const input = process.env.SEC || '';
const values = {};
for (const line of input.split(/\r?\n/)) {
  const match = /^(CF_ACCOUNT_ID|CF_API_TOKEN)=([^\s]+)\s*$/.exec(line.trim());
  if (match) {
    if (values[match[1]]) throw new Error('Duplicate Cloudflare credential in SEC');
    values[match[1]] = match[2];
  }
}
if (!/^[a-fA-F0-9]{32}$/.test(values.CF_ACCOUNT_ID || '') || !/^[A-Za-z0-9_-]{20,}$/.test(values.CF_API_TOKEN || '')) {
  throw new Error('SEC must contain CF_ACCOUNT_ID and CF_API_TOKEN on separate lines.');
}
if ((process.env.SETUP_KEY || '').length < 24 || /[\r\n]/.test(process.env.SETUP_KEY)) throw new Error('Set FANOTECH_SETUP_KEY to a unique random value of at least 24 characters.');
console.log('::add-mask::' + values.CF_API_TOKEN);
console.log('::add-mask::' + values.CF_ACCOUNT_ID);
fs.appendFileSync(process.env.GITHUB_ENV, `CLOUDFLARE_ACCOUNT_ID=${values.CF_ACCOUNT_ID}\nCLOUDFLARE_API_TOKEN=${values.CF_API_TOKEN}\n`);
