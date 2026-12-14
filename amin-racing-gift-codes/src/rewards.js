// Reward catalog, validation and resolution. The catalog mirrors the game's content
// (amin-racing-3d GameData / StoryData); the game ignores ids it does not know.

export const CATALOG = {
  // regular cars: ids 0..13 (GameData.cars)
  cars: [
    { id: 0, key: 'sports', fa: 'اسپرت', en: 'Sports', group: 'street' },
    { id: 1, key: 'muscle', fa: 'ماسل', en: 'Muscle', group: 'muscle' },
    { id: 2, key: 'suv', fa: 'شاسی‌بلند', en: 'SUV', group: 'offroad' },
    { id: 3, key: 'super', fa: 'سوپرکار', en: 'Hypercar', group: 'performance' },
    { id: 4, key: 'classic', fa: 'کلاسیک', en: 'Classic', group: 'street' },
    { id: 5, key: 'sedan', fa: 'سدان', en: 'Sedan', group: 'street' },
    { id: 6, key: 'pickup', fa: 'وانت', en: 'Pickup', group: 'offroad' },
    { id: 7, key: 'offroad', fa: 'آفرود', en: 'Off-road', group: 'offroad' },
    { id: 8, key: 'police', fa: 'پلیس', en: 'Police', group: 'performance' },
    { id: 9, key: 'race', fa: 'مسابقه‌ای', en: 'Race car', group: 'performance' },
    { id: 10, key: 'hatch', fa: 'هاچبک رالی', en: 'Rally hatch', group: 'street' },
    { id: 11, key: 'ev', fa: 'برقی GT', en: 'Electric GT', group: 'performance' },
    { id: 12, key: 'taxi', fa: 'تاکسی', en: 'Taxi', group: 'street' },
    { id: 13, key: 'drift', fa: 'کوپه دریفت', en: 'Drift coupe', group: 'muscle' },
    // Iranian street cars (build 7): ids after the mythic block, so old saves keep their ids
    { id: 29, key: 'ir206', fa: '۲۰۶', en: '206', group: 'iranian' },
    { id: 30, key: 'pride', fa: 'پراید', en: 'Pride', group: 'iranian' },
    { id: 31, key: 'peykan', fa: 'پیکان', en: 'Peykan', group: 'iranian' },
    { id: 32, key: 'samand', fa: 'سمند', en: 'Samand', group: 'iranian' },
    { id: 33, key: 'pars', fa: 'پارس', en: 'Pars', group: 'iranian' },
    { id: 34, key: 'zamyad', fa: 'وانت نیسان', en: 'Zamyad pickup', group: 'iranian' },
  ],
  // Mythic level N (1..15) is car id MYTHIC_BASE + N - 1
  mythicBase: 14,
  mythicLevels: 15,
  groups: {
    street: { fa: 'شهری', en: 'Street' },
    muscle: { fa: 'ماسل و دریفت', en: 'Muscle & drift' },
    offroad: { fa: 'آفرود', en: 'Off-road' },
    performance: { fa: 'پرقدرت', en: 'Performance' },
    mythic: { fa: 'افسانه‌ای', en: 'Mythic' },
    iranian: { fa: 'ایرانی', en: 'Iranian' },
  },
  upgradeCategories: ['engine', 'acceleration', 'top_speed', 'handling', 'braking', 'suspension', 'tires', 'nitro'],
  maxUpgradeLevel: 5,
  // story: chapter -> mission ids (StoryData: 3 chapters x 4 missions)
  chapters: [[0, 1, 2, 3], [4, 5, 6, 7], [8, 9, 10, 11]],
  maxMoney: 2000000000, // fits a signed 32-bit int with head-room
};

const ALL_REGULAR = CATALOG.cars.map((c) => c.id);
const ALL_MYTHIC = Array.from({ length: CATALOG.mythicLevels }, (_, i) => CATALOG.mythicBase + i);
const ALL_MISSIONS = CATALOG.chapters.flat();

export class RewardError extends Error {}
const fail = (msg) => { throw new RewardError(msg); };

const int = (v, lo, hi, name) => {
  const n = Number(v);
  if (!Number.isInteger(n) || n < lo || n > hi) fail(`${name} must be an integer ${lo}..${hi}`);
  return n;
};
const carIdOk = (id) => ALL_REGULAR.includes(id) || ALL_MYTHIC.includes(id);
const carTarget = (v, name) => {
  if (v === 'all' || v === 'owned' || v === 'selected') return v;
  const n = int(v, 0, 1000, name);
  if (!carIdOk(n)) fail(`${name}: unknown car ${n}`);
  return n;
};
const level = (v, name) => (v === 'max' ? 'max' : int(v, 0, CATALOG.maxUpgradeLevel, name));

/**
 * Validates and normalises one admin-supplied reward. Returns a clean object; throws RewardError.
 */
export function validateReward(r, nested = false) {
  if (!r || typeof r !== 'object') fail('reward must be an object');
  switch (r.type) {
    case 'money':
      if (r.unlimited === true) return { type: 'money', unlimited: true };
      return { type: 'money', amount: int(r.amount, 1, CATALOG.maxMoney, 'money.amount') };
    case 'unlock': {
      const scope = r.scope;
      if (scope === 'all') return { type: 'unlock', scope: 'all' };
      if (scope === 'chapter') return { type: 'unlock', scope, chapter: int(r.chapter, 0, CATALOG.chapters.length - 1, 'unlock.chapter') };
      if (scope === 'mission') {
        const m = int(r.mission, 0, 999, 'unlock.mission');
        if (!ALL_MISSIONS.includes(m)) fail(`unknown mission ${m}`);
        return { type: 'unlock', scope, mission: m };
      }
      return fail('unlock.scope must be mission | chapter | all');
    }
    case 'mythic': {
      const mode = r.mode;
      if (mode === 'all' || mode === 'highest') return { type: 'mythic', mode };
      if (mode === 'specific') return { type: 'mythic', mode, level: int(r.level, 1, CATALOG.mythicLevels, 'mythic.level') };
      if (mode === 'selected') {
        if (!Array.isArray(r.levels) || r.levels.length === 0 || r.levels.length > CATALOG.mythicLevels) fail('mythic.levels must be a non-empty list');
        const lv = [...new Set(r.levels.map((x) => int(x, 1, CATALOG.mythicLevels, 'mythic.levels[]')))].sort((a, b) => a - b);
        return { type: 'mythic', mode, levels: lv };
      }
      if (mode === 'random') {
        const min = int(r.min ?? 1, 1, CATALOG.mythicLevels, 'mythic.min');
        const max = int(r.max ?? CATALOG.mythicLevels, min, CATALOG.mythicLevels, 'mythic.max');
        return { type: 'mythic', mode, min, max };
      }
      return fail('mythic.mode must be specific | random | selected | highest | all');
    }
    case 'vehicle': {
      const mode = r.mode;
      if (mode === 'all') return { type: 'vehicle', mode };
      if (mode === 'specific') {
        const c = int(r.car, 0, 1000, 'vehicle.car');
        if (!carIdOk(c)) fail(`unknown car ${c}`);
        return { type: 'vehicle', mode, car: c };
      }
      if (mode === 'multiple') {
        if (!Array.isArray(r.cars) || r.cars.length === 0 || r.cars.length > 64) fail('vehicle.cars must be a non-empty list');
        const cars = [...new Set(r.cars.map((x) => int(x, 0, 1000, 'vehicle.cars[]')))];
        cars.forEach((c) => carIdOk(c) || fail(`unknown car ${c}`));
        return { type: 'vehicle', mode, cars: cars.sort((a, b) => a - b) };
      }
      if (mode === 'category' || mode === 'random_from_category') {
        if (!CATALOG.groups[r.category]) fail('vehicle.category must be one of ' + Object.keys(CATALOG.groups).join(', '));
        return { type: 'vehicle', mode, category: r.category };
      }
      return fail('vehicle.mode must be specific | multiple | all | category | random_from_category');
    }
    case 'upgrade': {
      const cat = r.category === 'all' ? 'all' : r.category;
      if (cat !== 'all' && !CATALOG.upgradeCategories.includes(cat)) fail('upgrade.category must be all or one of ' + CATALOG.upgradeCategories.join(', '));
      return { type: 'upgrade', car: carTarget(r.car ?? 'all', 'upgrade.car'), category: cat, level: level(r.level ?? 'max', 'upgrade.level') };
    }
    case 'upgrade_custom': {
      const cat = r.category === 'all' ? 'all' : r.category;
      if (cat !== 'all' && !CATALOG.upgradeCategories.includes(cat)) fail('upgrade_custom.category invalid');
      const from = int(r.from ?? 0, 0, CATALOG.maxUpgradeLevel, 'upgrade_custom.from');
      const to = level(r.to ?? 'max', 'upgrade_custom.to');
      const toN = to === 'max' ? CATALOG.maxUpgradeLevel : to;
      if (toN < from) fail('upgrade_custom.to must be >= from');
      const amount = int(r.amount ?? 0, 0, CATALOG.maxUpgradeLevel, 'upgrade_custom.amount');
      const permanent = r.permanent !== false;
      const out = { type: 'upgrade_custom', car: carTarget(r.car ?? 'selected', 'upgrade_custom.car'), category: cat, from, to, amount, permanent };
      if (!permanent) out.hours = int(r.hours ?? 24, 1, 24 * 90, 'upgrade_custom.hours');
      return out;
    }
    case 'everything_max':
      return { type: 'everything_max' };
    case 'message': {
      const text = typeof r.text === 'string' ? r.text.trim().slice(0, 300) : '';
      if (!text) fail('message.text is required');
      return { type: 'message', text };
    }
    case 'mystery': {
      // mystery box: the server picks ONE option (weighted) at redemption time
      if (nested) fail('a mystery box cannot contain another mystery box');
      if (!Array.isArray(r.options) || r.options.length < 2 || r.options.length > 10) fail('mystery.options: 2..10 options');
      const options = r.options.map((o, i) => {
        if (!o || typeof o !== 'object') fail(`mystery.options[${i}] must be an object`);
        const label = typeof o.label === 'string' ? o.label.trim().slice(0, 60) : '';
        if (!Array.isArray(o.rewards) || !o.rewards.length || o.rewards.length > 10) fail(`mystery.options[${i}].rewards: 1..10 rewards`);
        return { weight: int(o.weight ?? 1, 1, 1000, `mystery.options[${i}].weight`), label, rewards: o.rewards.map((x) => validateReward(x, true)) };
      });
      const title = typeof r.title === 'string' ? r.title.trim().slice(0, 60) : '';
      return { type: 'mystery', title, options };
    }
    default:
      return fail('unknown reward type: ' + r.type);
  }
}

export function validateRewards(list) {
  if (!Array.isArray(list) || list.length === 0) fail('at least one reward is required');
  if (list.length > 25) fail('at most 25 rewards per code');
  return list.map((r) => validateReward(r));
}

function randInt(lo, hi) {
  const span = hi - lo + 1;
  const buf = new Uint32Array(1);
  const limit = Math.floor(0x100000000 / span) * span;
  let x;
  do { crypto.getRandomValues(buf); x = buf[0]; } while (x >= limit);
  return lo + (x % span);
}

const carsOfGroup = (g) => (g === 'mythic' ? ALL_MYTHIC : CATALOG.cars.filter((c) => c.group === g).map((c) => c.id));

/**
 * Resolves rewards into concrete grants at redemption time (random picks happen here, on the
 * server, and are stored with the redemption). Output format consumed by the game:
 *  {g:'money', amount} | {g:'money_unlimited'} | {g:'missions', ids:[..]} | {g:'cars', ids:[..]}
 *  {g:'upgrade', cars: 'all'|'owned'|'selected'|[ids], cats:[..], level:N|'max'}
 *  {g:'upgrade_custom', cars, cats, from, to, amount, permanent, hours?}
 *  {g:'everything_max'}
 */
export function resolveRewards(rewards) {
  const out = [];
  for (const r of rewards) {
    switch (r.type) {
      case 'money':
        out.push(r.unlimited ? { g: 'money_unlimited' } : { g: 'money', amount: r.amount });
        break;
      case 'unlock':
        out.push({ g: 'missions', ids: r.scope === 'all' ? ALL_MISSIONS : r.scope === 'chapter' ? CATALOG.chapters[r.chapter] : [r.mission] });
        break;
      case 'mythic': {
        let lv;
        if (r.mode === 'all') lv = Array.from({ length: CATALOG.mythicLevels }, (_, i) => i + 1);
        else if (r.mode === 'highest') lv = [CATALOG.mythicLevels];
        else if (r.mode === 'specific') lv = [r.level];
        else if (r.mode === 'selected') lv = r.levels;
        else lv = [randInt(r.min, r.max)];
        out.push({ g: 'cars', ids: lv.map((l) => CATALOG.mythicBase + l - 1), mythic: lv });
        break;
      }
      case 'vehicle': {
        let ids;
        if (r.mode === 'all') ids = ALL_REGULAR;
        else if (r.mode === 'specific') ids = [r.car];
        else if (r.mode === 'multiple') ids = r.cars;
        else if (r.mode === 'category') ids = carsOfGroup(r.category);
        else { const g = carsOfGroup(r.category); ids = [g[randInt(0, g.length - 1)]]; }
        out.push({ g: 'cars', ids });
        break;
      }
      case 'upgrade':
        out.push({ g: 'upgrade', cars: typeof r.car === 'number' ? [r.car] : r.car, cats: r.category === 'all' ? CATALOG.upgradeCategories : [r.category], level: r.level });
        break;
      case 'upgrade_custom': {
        const g = { g: 'upgrade_custom', cars: typeof r.car === 'number' ? [r.car] : r.car, cats: r.category === 'all' ? CATALOG.upgradeCategories : [r.category], from: r.from, to: r.to, amount: r.amount, permanent: r.permanent };
        if (!r.permanent) g.hours = r.hours;
        out.push(g);
        break;
      }
      case 'everything_max':
        out.push({ g: 'everything_max' });
        break;
      case 'message':
        out.push({ g: 'message', text: r.text });
        break;
      case 'mystery': {
        const total = r.options.reduce((a, o) => a + o.weight, 0);
        let roll = randInt(1, total), pick = 0;
        for (let i = 0; i < r.options.length; i++) { roll -= r.options[i].weight; if (roll <= 0) { pick = i; break; } }
        const o = r.options[pick];
        out.push({ g: 'mystery', title: r.title, label: o.label, pick, count: r.options.length, chance: Math.round((o.weight / total) * 1000) / 10 });
        out.push(...resolveRewards(o.rewards));
        break;
      }
    }
  }
  return out;
}

const carName = (id, lang) => {
  if (id >= CATALOG.mythicBase && id < CATALOG.mythicBase + CATALOG.mythicLevels) return (lang === 'fa' ? 'افسانه‌ای سطح ' : 'Mythic level ') + (id - CATALOG.mythicBase + 1);
  const c = CATALOG.cars.find((x) => x.id === id);
  return c ? c[lang] : '#' + id;
};

/** Short human-readable summary (dashboard + API response). */
export function describeReward(r, lang = 'fa') {
  const fa = lang === 'fa';
  switch (r.type) {
    case 'money': return r.unlimited ? (fa ? 'پول نامحدود' : 'Unlimited money') : (fa ? `${r.amount.toLocaleString('en-US')} سکه` : `${r.amount.toLocaleString('en-US')} coins`);
    case 'unlock': return r.scope === 'all' ? (fa ? 'باز شدن همهٔ مراحل' : 'Unlock all missions') : r.scope === 'chapter' ? (fa ? `باز شدن فصل ${r.chapter + 1}` : `Unlock chapter ${r.chapter + 1}`) : (fa ? `باز شدن مرحلهٔ ${r.mission + 1}` : `Unlock mission ${r.mission + 1}`);
    case 'mythic': return r.mode === 'all' ? (fa ? 'همهٔ ماشین‌های افسانه‌ای' : 'All mythic cars') : r.mode === 'highest' ? (fa ? 'افسانه‌ای سطح ۱۵' : 'Mythic level 15') : r.mode === 'specific' ? (fa ? `افسانه‌ای سطح ${r.level}` : `Mythic level ${r.level}`) : r.mode === 'selected' ? (fa ? `افسانه‌ای سطوح ${r.levels.join('، ')}` : `Mythic levels ${r.levels.join(', ')}`) : (fa ? `افسانه‌ای تصادفی (${r.min} تا ${r.max})` : `Random mythic (${r.min}-${r.max})`);
    case 'vehicle': return r.mode === 'all' ? (fa ? 'همهٔ ماشین‌ها' : 'All cars') : r.mode === 'specific' ? carName(r.car, lang) : r.mode === 'multiple' ? r.cars.map((c) => carName(c, lang)).join(fa ? '، ' : ', ') : r.mode === 'category' ? (fa ? `همهٔ ماشین‌های گروه ${CATALOG.groups[r.category].fa}` : `All ${CATALOG.groups[r.category].en} cars`) : (fa ? `یک ماشین تصادفی از گروه ${CATALOG.groups[r.category].fa}` : `Random ${CATALOG.groups[r.category].en} car`);
    case 'upgrade': return (fa ? 'ارتقای ' : 'Upgrade ') + (r.category === 'all' ? (fa ? 'همه' : 'all') : r.category) + (fa ? ' تا ' : ' to ') + (r.level === 'max' ? (fa ? 'حداکثر' : 'max') : r.level) + ' — ' + (typeof r.car === 'number' ? carName(r.car, lang) : r.car);
    case 'upgrade_custom': return (fa ? 'ارتقای سفارشی ' : 'Custom upgrade ') + `${r.category} ${r.from}→${r.to}` + (r.amount ? ` +${r.amount}` : '') + (r.permanent ? '' : (fa ? ` (موقت ${r.hours} ساعت)` : ` (${r.hours} h)`));
    case 'everything_max': return fa ? 'همه‌چیز حداکثر' : 'EVERYTHING MAX';
    case 'message': return (fa ? 'پیام: ' : 'Message: ') + r.text.slice(0, 40);
    case 'mystery': return (fa ? `🎁 جعبهٔ شانس${r.title ? ' «' + r.title + '»' : ''} (${r.options.length} گزینه)` : `🎁 Mystery box${r.title ? ' "' + r.title + '"' : ''} (${r.options.length} options)`);
    default: return r.type;
  }
}
