const fs = require('node:fs');
const text = fs.readFileSync(process.argv[2], 'utf8');
const urls = [...new Set(text.match(/https:\/\/fanotech-inspired\.[a-z0-9-]+\.workers\.dev\b/gi) || [])];
if (urls.length !== 1) { console.error('::error::Could not determine the Worker URL from Wrangler output.'); process.exit(1); }
console.log(`::notice::Deployed site: ${urls[0]}`);
fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, `Deployed site: ${urls[0]}\n`);
fs.appendFileSync(process.env.GITHUB_ENV, `SITE_URL=${urls[0]}\n`);
