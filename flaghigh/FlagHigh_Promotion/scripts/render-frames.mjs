#!/usr/bin/env node
/**
 * Render 1080×1920 (9:16) promo frames for every campaign language.
 *
 * Each frame is an HTML card composed from:
 *   - a REAL screenshot of the running FlagHigh app (captured by capture.mjs)
 *   - localized on-screen copy (copy.mjs)
 *   - self-hosted fonts served by the dev server (Vazirmatn / Inter / Noto)
 *
 * Frames are written to FlagHigh_Promotion/assets/frames/<lang>/<nn>-<key>.png
 * and a timeline manifest to FlagHigh_Promotion/assets/frames/timeline.json.
 *
 * Usage: node FlagHigh_Promotion/scripts/render-frames.mjs [--base http://127.0.0.1:5173] [--langs fa,en]
 */
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import { COPY, LANGS } from './copy.mjs';

const require = createRequire(import.meta.url);
const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const PROMO = resolve(ROOT, 'FlagHigh_Promotion');
const SHOTS = resolve(PROMO, 'assets', 'screenshots');
const FRAMES = resolve(PROMO, 'assets', 'frames');
const args = process.argv.slice(2);
const arg = (name, dflt) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : dflt; };
const BASE = arg('--base', process.env.FLAGHIGH_PROMO_BASE || 'http://127.0.0.1:5173');
const LANGS_SEL = arg('--langs', LANGS.join(',')).split(',');

mkdirSync(FRAMES, { recursive: true });

let pw;
try { pw = require(resolve(ROOT, 'node_modules/playwright-core')); } catch { pw = require(resolve(ROOT, '.tools/node_modules/playwright-core')); }

async function launchBrowser() {
  const chromiumPath = resolve(ROOT, '.tools/node_modules/@sparticuz/chromium');
  if (existsSync(chromiumPath)) {
    const chromium = (await import(`file://${chromiumPath}/build/index.js`)).default;
    const exe = await chromium.executablePath();
    const libDir = resolve(ROOT, '.tools/chromium-libs');
    if (existsSync(libDir)) process.env.LD_LIBRARY_PATH = `${libDir}:${process.env.LD_LIBRARY_PATH || ''}`;
    return pw.chromium.launch({
      executablePath: exe,
      args: [...chromium.args, '--no-sandbox', '--disable-dev-shm-usage', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'],
      headless: true,
    });
  }
  return pw.chromium.launch({ headless: true });
}

const FONT_FAMILY = {
  fa: "'Vazirmatn', 'Inter', sans-serif",
  ar: "'Vazirmatn', 'Noto Sans Arabic', sans-serif",
  hi: "'Noto Sans Devanagari', 'Inter', sans-serif",
  ja: "'Noto Sans JP', 'Inter', sans-serif",
  zh: "'Noto Sans SC', 'Inter', sans-serif",
};
const fontFor = (lang) => FONT_FAMILY[lang] || "'Inter', 'Vazirmatn', sans-serif";

const FONT_CSS = `
@font-face { font-family: 'Vazirmatn'; src: url('${BASE}/fonts/Vazirmatn-Bold.woff2') format('woff2'); font-weight: 700; font-style: normal; font-display: block; }
@font-face { font-family: 'Vazirmatn'; src: url('${BASE}/fonts/Vazirmatn-ExtraBold.woff2') format('woff2'); font-weight: 800; font-style: normal; font-display: block; }
@font-face { font-family: 'Vazirmatn'; src: url('${BASE}/fonts/Vazirmatn-Regular.woff2') format('woff2'); font-weight: 400; font-style: normal; font-display: block; }
`;

function esc(s) {
  return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

function frameHtml(lang, scene, opts = {}) {
  const c = COPY[lang];
  const isRtl = c.dir === 'rtl';
  const fam = fontFor(lang);
  const b64 = opts.screenshot ? `data:image/jpeg;base64,${readFileSync(opts.screenshot).toString('base64')}` : '';
  const scrim = opts.scrim ?? 0.72;
  const tag = lang.toUpperCase();
  const isTitle = opts.kind === 'title';
  const isCta = opts.kind === 'cta';

  const titleStyle = `font-family:${fam};font-weight:800;font-size:${isTitle ? 108 : 78}px;line-height:1.14;letter-spacing:-0.01em;`;
  const subStyle = `font-family:${fam};font-weight:400;font-size:${isTitle ? 40 : 38}px;line-height:1.55;`;

  return `<!doctype html>
<html lang="${lang}" dir="${c.dir}">
<head>
<meta charset="utf-8"/>
<link rel="stylesheet" href="${BASE}/fonts/inter.css"/>
<link rel="stylesheet" href="${BASE}/fonts/noto/noto-fonts.css"/>
<style>
${FONT_CSS}
* { box-sizing: border-box; margin: 0; padding: 0; }
html, body { width: 1080px; height: 1920px; overflow: hidden; background: #070c18; }
.stage { position: relative; width: 1080px; height: 1920px; overflow: hidden; background: radial-gradient(1300px 1000px at 50% 20%, #10203d 0%, #070c18 65%); }
.shot { position: absolute; left: 0; top: 0; width: 1080px; height: 1920px; object-fit: cover; opacity: ${opts.shotOpacity ?? 1}; }
${isTitle || isCta ? '' : `.shot { top: 0; height: 1920px; object-fit: cover; object-position: top center; }
.appbar-cover { position: absolute; left: 0; right: 0; top: 0; height: 148px; background: #070c18; }
.seam { position: absolute; left: 0; right: 0; top: 142px; height: 34px; background: linear-gradient(to bottom, #070c18 0%, rgba(7,12,24,0.9) 45%, rgba(7,12,24,0) 100%); }`}
.scrim { position: absolute; left: 0; right: 0; bottom: 0; height: ${isTitle || isCta ? '100%' : '940px'};
  background: ${isTitle || isCta
    ? `linear-gradient(to bottom, rgba(7,12,24,0.86) 0%, rgba(7,12,24,0.72) 45%, rgba(7,12,24,0.92) 100%)`
    : `linear-gradient(to top, rgba(7,12,24,1) 0%, rgba(7,12,24,1) 40%, rgba(7,12,24,0.96) 58%, rgba(7,12,24,0.72) 74%, rgba(7,12,24,0) 100%)`}; }
.topbar { position: absolute; left: 0; right: 0; top: 0; height: ${isTitle || isCta ? '210' : '148'}px; display: flex; align-items: center; justify-content: space-between; padding: 0 56px; background: #070c18; ${isTitle || isCta ? 'background: transparent;' : 'border-bottom: 1px solid rgba(255,255,255,0.06);'} }
.brand { display: flex; align-items: center; gap: 16px; font-family: ${fam}; font-weight: 800; font-size: 40px; color: #fff; letter-spacing: -0.01em; }
.mark { display: inline-grid; place-items: center; width: 64px; height: 64px; border-radius: 16px; background: linear-gradient(135deg, #22d3ee 0%, #0284c7 100%); color: #04101c; font-size: 40px; font-weight: 900; }
.brand .hl { color: #22d3ee; }
.langbadge { padding: 12px 26px; border-radius: 999px; border: 1px solid rgba(34,211,238,0.35); background: rgba(34,211,238,0.10); color: #67e8f9; font-family: ${fam}; font-weight: 700; font-size: 28px; letter-spacing: 0.08em; }
.copy { position: absolute; left: 64px; right: 64px; ${isTitle || isCta ? 'top: 50%; transform: translateY(-50%); text-align: center;' : 'bottom: 190px; text-align: ' + (isRtl ? 'right' : 'left') + ';'} }
.kicker { display: inline-block; margin-bottom: 22px; padding: 10px 22px; border-radius: 999px; background: rgba(34,211,238,0.14); border: 1px solid rgba(34,211,238,0.34); color: #67e8f9; font-family: ${fam}; font-weight: 700; font-size: 28px; letter-spacing: 0.02em; }
.title { color: #ffffff; ${titleStyle} text-wrap: balance; text-shadow: 0 4px 30px rgba(0,0,0,0.55); }
.sub { margin-top: 24px; color: #d7e2f0; ${subStyle} text-wrap: pretty; text-shadow: 0 2px 18px rgba(0,0,0,0.6); }
.cta { display: inline-block; margin-top: 44px; padding: 28px 62px; border-radius: 999px; background: linear-gradient(135deg, #22d3ee 0%, #0ea5e9 100%); color: #04101c; font-family: ${fam}; font-weight: 800; font-size: 48px; box-shadow: 0 18px 60px rgba(34,211,238,0.35); }
.url { margin-top: 30px; color: #7dd3fc; font-family: ${fam}; font-weight: 700; font-size: 34px; letter-spacing: 0.02em; }
.dots { position: absolute; left: 0; right: 0; bottom: 132px; display: flex; justify-content: center; gap: 14px; }
.dot { width: 14px; height: 14px; border-radius: 999px; background: rgba(255,255,255,0.24); }
.dot.on { width: 48px; background: #22d3ee; }
.footer { position: absolute; left: 64px; right: 64px; bottom: 72px; display: flex; justify-content: space-between; align-items: center; color: rgba(148,163,184,0.9); font-family: ${fam}; font-size: 24px; }
</style>
</head>
<body>
<div class="stage">
  ${b64 ? `<img class="shot" src="${b64}" alt=""/>` : ''}
  ${isTitle || isCta ? '' : '<div class="appbar-cover"></div><div class="seam"></div>'}
  <div class="scrim"></div>
  <div class="topbar">
    <div class="brand"><span class="mark">F</span><span>Flag<span class="hl">High</span></span></div>
    <div class="langbadge">${esc(tag)}</div>
  </div>
  <div class="copy">
    <div class="title">${esc(scene.title)}</div>
    ${scene.text ? `<div class="sub">${esc(scene.text)}</div>` : ''}
    ${isCta ? `<div class="cta">${esc(c.cta)}</div><div class="url">flaghigh.example.com</div>` : ''}
  </div>
  <div class="dots">${(opts.dotCount || 6) > 0 ? Array.from({ length: opts.dotCount || 6 }, (_, i) => `<span class="dot ${i === (opts.dotIndex ?? 0) ? 'on' : ''}"></span>`).join('') : ''}</div>
  <div class="footer"><span>${esc(c.tagline)}</span><span>FlagHigh promo · 9:16</span></div>
</div>
</body>
</html>`;
}

/** Frame plan per language. `narration` drives the TTS and the SRT; `seconds` is the visual duration. */
function buildPlan(lang) {
  const c = COPY[lang];
  const s = c.scenes;
  const shot = (k) => resolve(SHOTS, `${lang}-${k}.jpg`);
  const use = (k) => (existsSync(shot(k)) ? shot(k) : null);
  const plan = [
    { id: '00-title', key: 'title', kind: 'title', shot: use('globe'), dotIndex: 0,
      scene: { title: c.tagline, text: '' }, narration: c.tagline, minSeconds: 5.0, shotOpacity: 0.18, scrim: 0.30 },
    { id: '01-globe', key: 'globe', shot: use('globe'), dotIndex: 1,
      scene: s[0], narration: s[0].narration, minSeconds: 6.2, shotOpacity: 1, scrim: 0.60, kicker: s[0].title },
    { id: '02-city', key: 'city', shot: use('city'), dotIndex: 2,
      scene: s[1], narration: s[1].narration, minSeconds: 6.2, shotOpacity: 1, scrim: 0.62, kicker: s[1].title },
    { id: '03-leaderboard', key: 'leaderboard', shot: use('leaderboard'), dotIndex: 3,
      scene: s[2], narration: s[2].narration, minSeconds: 6.2, shotOpacity: 1, scrim: 0.62, kicker: s[2].title },
    { id: '04-team', key: 'team', shot: use('team'), dotIndex: 4,
      scene: s[3], narration: s[3].narration, minSeconds: 6.2, shotOpacity: 1, scrim: 0.62, kicker: s[3].title },
    { id: '05-challenges', key: 'challenges', shot: use('challenges'), dotIndex: 5,
      scene: s[4], narration: s[4].narration, minSeconds: 6.2, shotOpacity: 1, scrim: 0.62, kicker: s[4].title },
    { id: '06-cta', key: 'cta', kind: 'cta', shot: use('globe'), dotIndex: 6,
      scene: { title: c.tagline, text: '' }, narration: c.cta, minSeconds: 5.2, shotOpacity: 0.22, scrim: 0.30 },
  ];
  return plan;
}

const browser = await launchBrowser();
const timeline = {};
try {
  for (const lang of LANGS_SEL) {
    const dir = resolve(FRAMES, lang);
    mkdirSync(dir, { recursive: true });
    const ctx = await browser.newContext({ viewport: { width: 1080, height: 1920 }, deviceScaleFactor: 1, locale: lang });
    const page = await ctx.newPage();
    // Serve the HTML from the dev-server origin so fonts/css resolve same-origin.
    await page.route(`${BASE}/__promo__/**`, async (route) => {
      const url = new URL(route.request().url());
      const raw = url.searchParams.get('d');
      let html = '<!doctype html><html><body></body></html>';
      if (raw) {
        try { html = JSON.parse(Buffer.from(raw, 'base64').toString('utf8')).html || html; } catch { /* keep placeholder */ }
      }
      await route.fulfill({ status: 200, contentType: 'text/html; charset=utf-8', body: html });
    });

    const plan = buildPlan(lang);
    const out = [];
    for (const item of plan) {
      const html = frameHtml(lang, item.scene, {
        screenshot: item.shot, kind: item.kind, dotIndex: item.dotIndex, dotCount: plan.length,
        shotOpacity: item.shotOpacity, scrim: item.scrim, kicker: item.kicker,
      });
      const data = Buffer.from(JSON.stringify({ html })).toString('base64');
      await page.goto(`${BASE}/__promo__/frame?d=${encodeURIComponent(data)}`, { waitUntil: 'load' });
      await page.evaluate(async () => { await document.fonts.ready; });
      await page.waitForTimeout(250);
      const file = resolve(dir, `${item.id}.png`);
      await page.screenshot({ path: file, type: 'png' });
      out.push({
        id: item.id, key: item.key, file, narration: item.narration, minSeconds: item.minSeconds,
        onScreen: item.scene.title, text: item.scene.text || '',
      });
    }
    timeline[lang] = out;
    console.log(`✓ ${lang}: ${out.length} frames → ${dir}`);
    await ctx.close();
  }
} finally {
  await browser.close();
}

writeFileSync(resolve(FRAMES, 'timeline.json'), JSON.stringify(timeline, null, 2));
console.log(`Frames rendered to ${FRAMES}`);
