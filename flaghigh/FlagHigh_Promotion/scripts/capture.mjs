#!/usr/bin/env node
/**
 * Capture real FlagHigh screenshots for the promo campaign (9:16, all 12 locales).
 *
 * Requires the dev server (or any deployed FlagHigh URL) to be running.
 * Usage:
 *   node FlagHigh_Promotion/scripts/capture.mjs [--base http://127.0.0.1:5173] [--langs fa,en] [--no-auth]
 *
 * It drives the real application in headless Chromium:
 *   - signs in via the dev OTP flow (creates a throwaway user per language)
 *   - opens the globe, a city page, participates once (real +1 to the demo DB),
 *     the leaderboard, challenges and a team page
 *   - saves JPEG screenshots + a JSON manifest in FlagHigh_Promotion/assets/screenshots/
 */
import { existsSync, mkdirSync, writeFileSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const PROMO = resolve(ROOT, 'FlagHigh_Promotion');
const SHOTS = resolve(PROMO, 'assets', 'screenshots');
const args = process.argv.slice(2);
const arg = (name, dflt) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : dflt; };
const BASE = arg('--base', process.env.FLAGHIGH_PROMO_BASE || 'http://127.0.0.1:5173');
const LANGS = arg('--langs', 'fa,en,ar,es,fr,de,pt,tr,hi,zh,ja,ru').split(',');
const skipAuth = args.includes('--no-auth');

mkdirSync(SHOTS, { recursive: true });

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

const manifest = { capturedAt: new Date().toISOString(), base: BASE, viewport: { width: 540, height: 960, dsf: 2 }, languages: {} };

async function shot(page, lang, name) {
  const file = resolve(SHOTS, `${lang}-${name}.jpg`);
  await page.screenshot({ path: file, type: 'jpeg', quality: 86 });
  return file;
}

async function signIn(page, lang, email) {
  await page.goto(`${BASE}/auth?lang=${lang}`, { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('form:not(.hidden) input[type=email]', { timeout: 20000 });
  await page.fill('form:not(.hidden) input[type=email]', email);
  await page.click('form:not(.hidden) button[type=submit]');
  await page.waitForSelector('[data-dev-code]', { timeout: 20000 });
  const code = (await page.textContent('[data-dev-code]'))?.trim() || '';
  if (!/^\d{6}$/.test(code)) throw new Error(`dev code missing for ${email} (got "${code}") — is EMAIL_MODE=dev?`);
  const inputs = page.locator('form:not(.hidden) input');
  const count = await inputs.count();
  for (let i = 0; i < count; i++) {
    const ph = (await inputs.nth(i).getAttribute('placeholder')) || '';
    const max = (await inputs.nth(i).getAttribute('maxlength')) || '';
    if (max === '6' || /code|کد|رمز/i.test(ph) || i === 0) { await inputs.nth(i).fill(code); break; }
  }
  for (let i = 0; i < count; i++) {
    const ph = (await inputs.nth(i).getAttribute('placeholder')) || '';
    const max = (await inputs.nth(i).getAttribute('maxlength')) || '';
    if (max !== '6' && /user|نام|user/i.test(ph)) { await inputs.nth(i).fill(`promo_${lang}_${Date.now().toString(36).slice(-4)}`); break; }
  }
  await page.click('form:not(.hidden) button[type=submit]');
  await page.waitForTimeout(1800);
}

const browser = await launchBrowser();
try {
  for (const lang of LANGS) {
    const ctx = await browser.newContext({ viewport: { width: 540, height: 960 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true, locale: lang === 'fa' ? 'fa-IR' : lang });
    const page = await ctx.newPage();
    const files = {};
    const errors = [];
    page.on('pageerror', (e) => errors.push(e.message));

    // 1) Globe / home (wait for the MapLibre canvas and the stats)
    await page.goto(`${BASE}/?lang=${lang}`, { waitUntil: 'domcontentloaded' });
    await page.waitForSelector('#view h1', { timeout: 20000 });
    await page.waitForSelector('#fh-map canvas', { timeout: 25000 }).catch(() => {});
    await page.waitForTimeout(3200);
    // Scroll just past the hero so the globe dominates the frame
    const mapY = await page.evaluate(() => {
      const el = document.querySelector('#fh-map');
      if (!el) return 0;
      const r = el.getBoundingClientRect();
      return Math.max(0, r.top + window.scrollY - 56);
    });
    await page.evaluate((y) => window.scrollTo(0, y), mapY);
    await page.waitForTimeout(1800);
    files.globe = await shot(page, lang, 'globe');
    await page.evaluate(() => window.scrollTo(0, 0));
    await page.waitForTimeout(400);
    files.home = await shot(page, lang, 'home');

    // 2) Sign in (real flow) unless --no-auth
    let authed = false;
    if (!skipAuth) {
      try {
        await signIn(page, lang, `promo_${lang}_${Date.now()}@example.com`);
        authed = await page.evaluate(async () => { const r = await fetch('/api/v1/me'); const j = await r.json(); return !!j.authenticated; });
      } catch (e) {
        errors.push('sign-in: ' + String(e.message || e));
      }
    }

    // 3) City page — participate for real (+1) and capture the cooldown state
    await page.goto(`${BASE}/city/tehran?lang=${lang}`, { waitUntil: 'domcontentloaded' });
    await page.waitForSelector('#view h1', { timeout: 20000 });
    await page.waitForTimeout(1200);
    if (authed) {
      const btn = page.locator('[data-participate]').first();
      if (await btn.count()) {
        const disabled = await btn.isDisabled().catch(() => false);
        if (!disabled) {
          await btn.click();
          await page.waitForTimeout(1600);
        }
      }
    }
    await page.waitForTimeout(700);
    await page.evaluate(() => { const el = document.querySelector('#view h1'); if (el) window.scrollTo(0, Math.max(0, el.getBoundingClientRect().top + window.scrollY - 70)); });
    await page.waitForTimeout(500);
    files.city = await shot(page, lang, 'city');

    // 4) Leaderboard (countries tab)
    await page.goto(`${BASE}/leaderboard?tab=countries&lang=${lang}`, { waitUntil: 'domcontentloaded' });
    await page.waitForSelector('table tbody tr', { timeout: 20000 });
    await page.waitForTimeout(900);
    files.leaderboard = await shot(page, lang, 'leaderboard');

    // 5) Challenges list
    await page.goto(`${BASE}/challenges?lang=${lang}`, { waitUntil: 'domcontentloaded' });
    await page.waitForSelector('#view h1', { timeout: 20000 });
    await page.waitForTimeout(900);
    files.challenges = await shot(page, lang, 'challenges');

    // 6) Team page
    await page.goto(`${BASE}/team/demo-persian-stars?lang=${lang}`, { waitUntil: 'domcontentloaded' });
    await page.waitForSelector('#view h1', { timeout: 20000 });
    await page.waitForTimeout(900);
    files.team = await shot(page, lang, 'team');

    manifest.languages[lang] = { authed, files, errors };
    console.log(`✓ ${lang}: ${Object.keys(files).length} screenshots${authed ? ' (signed in)' : ''}${errors.length ? ' — errors: ' + errors.join(' | ') : ''}`);
    await ctx.close();
  }
} finally {
  await browser.close();
}

writeFileSync(resolve(SHOTS, 'manifest.json'), JSON.stringify(manifest, null, 2));
console.log(`Screenshots saved to ${SHOTS}`);
