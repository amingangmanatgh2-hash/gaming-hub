#!/usr/bin/env node
/**
 * FlagHigh E2E smoke test with real headless Chromium.
 *
 * Exercises the running app (default http://127.0.0.1:5173) at desktop and
 * mobile viewports:
 *   /  → globe canvas renders, stats load, search works, no console errors
 *   /leaderboard → rows render for all four tabs
 *   /city/tehran → page renders with the participation card
 *   /country/iran → cities table
 *   /challenges → list and detail
 *   /u/demo_tehran → profile
 *   /auth → email step renders
 *   /panel → admin login gate renders
 *   /rules /privacy /terms /about → static pages render
 *   Persian RTL: html[dir=rtl], Vazirmatn font loaded
 * Also saves screenshots into tests/e2e/screenshots/.
 *
 * Usage: node tests/e2e/run.mjs [--base http://127.0.0.1:5173] [--no-screenshots]
 */
import { existsSync, mkdirSync } from 'node:fs';
import { resolve } from 'node:path';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const args = process.argv.slice(2);
const baseIdx = args.indexOf('--base');
const BASE = baseIdx >= 0 ? args[baseIdx + 1] : (process.env.FLAGHIGH_E2E_BASE || 'http://127.0.0.1:5173');
const wantShots = !args.includes('--no-screenshots');
const OUT = resolve('tests/e2e/screenshots');
if (wantShots) mkdirSync(OUT, { recursive: true });

// Resolve playwright-core from the project or the bundled .tools copy.
let pw;
try { pw = require('playwright-core'); } catch { pw = require(resolve('.tools/node_modules/playwright-core')); }

async function launchBrowser() {
  const chromiumPath = resolve('.tools/node_modules/@sparticuz/chromium');
  if (existsSync(chromiumPath)) {
    const chromium = (await import(`file://${chromiumPath}/build/index.js`)).default;
    const exe = await chromium.executablePath();
    const libDir = resolve('.tools/chromium-libs');
    if (existsSync(libDir)) process.env.LD_LIBRARY_PATH = `${libDir}:${process.env.LD_LIBRARY_PATH || ''}`;
    return pw.chromium.launch({ executablePath: exe, args: [...chromium.args, '--no-sandbox', '--disable-dev-shm-usage', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'], headless: true });
  }
  return pw.chromium.launch({ headless: true });
}

const results = [];
const failures = [];
function check(name, ok, detail = '') {
  results.push({ name, ok, detail });
  if (!ok) failures.push(`${name}${detail ? ' — ' + detail : ''}`);
  console.log(`${ok ? '✓' : '✗'} ${name}${detail ? ' — ' + detail : ''}`);
}

const routes = [
  { path: '/', waitFor: 'main, #view', name: 'home' },
  { path: '/?lang=fa', waitFor: '#view', name: 'home-fa' },
  { path: '/leaderboard', waitFor: 'table.data-table tbody tr', name: 'leaderboard' },
  { path: '/?lang=en', waitFor: '#view', name: 'home-en' },
  { path: '/leaderboard?tab=countries', waitFor: 'table tbody tr', name: 'leaderboard-countries' },
  { path: '/leaderboard?tab=teams', waitFor: 'table tbody tr', name: 'leaderboard-teams' },
  { path: '/leaderboard?tab=users', waitFor: 'table tbody tr', name: 'leaderboard-users' },
  { path: '/city/tehran', waitFor: 'h1', name: 'city' },
  { path: '/country/iran', waitFor: 'h1', name: 'country' },
  { path: '/challenges', waitFor: 'article', name: 'challenges' },
  { path: '/challenges/demo-city-sprint', waitFor: 'h1', name: 'challenge-detail' },
  { path: '/u/demo_tehran', waitFor: 'h1', name: 'profile' },
  { path: '/team/demo-persian-stars', waitFor: 'h1', name: 'team' },
  { path: '/auth', waitFor: 'form input[type=email]', name: 'auth' },
  { path: '/settings', waitFor: 'h1', name: 'settings' },
  { path: '/panel', waitFor: 'h1', name: 'panel' },
  { path: '/about', waitFor: 'h1', name: 'about' },
  { path: '/rules', waitFor: 'h1', name: 'rules' },
  { path: '/privacy', waitFor: 'h1', name: 'privacy' },
  { path: '/terms', waitFor: 'h1', name: 'terms' },
  { path: '/definitely-not-a-route', waitFor: '#view', name: 'not-found' },
];

const browser = await launchBrowser();
let consoleErrors = [];
try {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'en-US' });
  const page = await context.newPage();
  page.on('console', (m) => { if (m.type() === 'error') consoleErrors.push(m.text()); });
  page.on('pageerror', (e) => consoleErrors.push('pageerror: ' + e.message));

  for (const r of routes) {
    consoleErrors = [];
    const resp = await page.goto(BASE + r.path, { waitUntil: 'domcontentloaded', timeout: 30000 });
    let ok = resp && resp.status() === 200;
    try { await page.waitForSelector(r.waitFor, { timeout: 15000 }); } catch { ok = false; }
    await page.waitForTimeout(600);
    // Ignore expected network errors for missing optional bits; report real JS errors.
    const realErrors = consoleErrors.filter((e) => !/favicon|Failed to load resource.*404/.test(e));
    check(`route ${r.name}`, ok && realErrors.length === 0, [ok ? '' : 'selector missing', realErrors.slice(0, 2).join(' | ')].filter(Boolean).join(' · '));
    if (wantShots && ['home', 'home-fa', 'leaderboard', 'city', 'challenges', 'challenge-detail', 'profile', 'team', 'auth', 'panel'].includes(r.name)) {
      await page.screenshot({ path: resolve(OUT, `${r.name}.png`) });
    }
  }

  // Persian RTL + font check
  await page.goto(BASE + '/?lang=fa', { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('#view h1', { timeout: 15000 });
  await page.waitForTimeout(500);
  const dir = await page.getAttribute('html', 'dir');
  const lang = await page.getAttribute('html', 'lang');
  check('fa locale sets dir=rtl + lang=fa', dir === 'rtl' && lang === 'fa', `dir=${dir} lang=${lang}`);
  const fontLoaded = await page.evaluate(async () => { await document.fonts.ready; return document.fonts.check('16px Vazirmatn'); });
  check('Vazirmatn webfont loaded', fontLoaded === true);
  const h1Text = await page.textContent('#view h1');
  check('fa home headline is Persian', /[\u0600-\u06FF]/.test(h1Text || ''), (h1Text || '').slice(0, 40));

  // Map: canvas exists and stats section populated
  await page.goto(BASE + '/?lang=en', { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('#view h1', { timeout: 15000 });
  let mapOk = false;
  try {
    await page.waitForSelector('#fh-map canvas', { timeout: 20000 });
    mapOk = true;
  } catch { mapOk = false; }
  check('home map canvas renders (MapLibre)', mapOk);
  await page.waitForTimeout(1500);
  const statValues = await page.$$eval('section .card .text-2xl', (els) => els.map((e) => e.textContent.trim()).slice(0, 6));
  check('home stats show real counts', statValues.some((v) => Number(v.replace(/[^\d]/g, '')) >= 250), statValues.join(', '));
  const homeLeaders = await page.$$eval('a[href^="/country/"]', (els) => els.length);
  check('home top countries rendered', homeLeaders > 0, `${homeLeaders} links`);
  if (wantShots) await page.screenshot({ path: resolve(OUT, 'home-map.png'), fullPage: false });

  // Search interaction
  const searchInput = page.locator('header input[type=search]').first();
  await searchInput.fill('teh');
  await page.waitForTimeout(700);
  const searchHits = await page.locator('header a[href="/city/tehran"]').count();
  check('header search finds Tehran', searchHits > 0, `${searchHits} hit(s)`);

  // Leaderboard tabs data check
  await page.goto(BASE + '/leaderboard?tab=cities', { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('table.data-table tbody tr', { timeout: 15000 });
  const rowsCount = await page.locator('table.data-table tbody tr').count();
  check('leaderboard cities rows render', rowsCount > 0, `${rowsCount} rows`);
  const firstScore = await page.locator('table.data-table tbody tr').first().locator('td').last().textContent();
  check('leaderboard first city has non-zero score', Number((firstScore || '').replace(/[^\d]/g, '')) > 0, firstScore || '');

  // City page participation gating (signed out → sign in call to action)
  await page.goto(BASE + '/city/tehran', { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('#view h1', { timeout: 15000 });
  await page.waitForTimeout(500);
  const cta = await page.locator('a[href^="/auth"]').count();
  check('city page shows sign-in CTA when signed out', cta > 0, `${cta} link(s)`);

  // Mobile viewport checks
  const mobile = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, locale: 'en-US', deviceScaleFactor: 2 });
  const mp = await mobile.newPage();
  const mErrors = [];
  mp.on('pageerror', (e) => mErrors.push(e.message));
  await mp.goto(BASE + '/?lang=en', { waitUntil: 'domcontentloaded' });
  await mp.waitForSelector('#view h1', { timeout: 15000 });
  await mp.waitForTimeout(1200);
  const overflow = await mp.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  check('mobile home: no horizontal overflow', overflow <= 2, `overflow=${overflow}px`);
  const menuBtn = mp.locator('header button[aria-label]').last();
  check('mobile menu button visible', await menuBtn.isVisible());
  if (wantShots) await mp.screenshot({ path: resolve(OUT, 'mobile-home.png') });
  await mp.goto(BASE + '/leaderboard?tab=countries&lang=en', { waitUntil: 'domcontentloaded' });
  await mp.waitForSelector('table tbody tr', { timeout: 15000 });
  await mp.waitForTimeout(400);
  const mOverflow2 = await mp.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  check('mobile leaderboard: no horizontal overflow', mOverflow2 <= 2, `overflow=${mOverflow2}px`);
  if (wantShots) await mp.screenshot({ path: resolve(OUT, 'mobile-leaderboard.png') });
  await mp.goto(BASE + '/city/tehran?lang=fa', { waitUntil: 'domcontentloaded' });
  await mp.waitForSelector('#view h1', { timeout: 15000 });
  await mp.waitForTimeout(400);
  const mDir = await mp.getAttribute('html', 'dir');
  check('mobile fa city page rtl', mDir === 'rtl');
  if (wantShots) await mp.screenshot({ path: resolve(OUT, 'mobile-city-fa.png') });
  await mobile.close();
  check('mobile: no page errors', mErrors.length === 0, mErrors.slice(0, 2).join(' | '));
  await context.close();
} finally {
  await browser.close();
}

console.log(`\nE2E summary: ${results.filter((r) => r.ok).length}/${results.length} checks passed`);
if (failures.length) { console.log('FAILURES:'); for (const f of failures) console.log('  - ' + f); process.exit(1); }
console.log('E2E OK');
