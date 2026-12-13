const fs = require('node:fs');
const text = fs.readFileSync(process.argv[2], 'utf8');
const urls = [...new Set(text.match(/https:\/\/fanotech-inspired\.[a-z0-9-]+\.workers\.dev\b/gi) || [])];
if (urls.length !== 1) { console.error('::warning::Could not determine the Worker URL from Wrangler output.'); process.exit(0); }
console.log(`::notice::Deployed site: ${urls[0]}`);
fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, `Deployed site: ${urls[0]}\n`);
