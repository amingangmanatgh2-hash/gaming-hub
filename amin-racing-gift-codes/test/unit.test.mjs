import test from 'node:test';
import assert from 'node:assert/strict';
import { canonical, displayForm, randomCode, ALPHABET } from '../src/codes.js';
import { validateRewards, resolveRewards, RewardError, CATALOG } from '../src/rewards.js';

test('canonical form ignores case, dashes, spaces and Persian digits', () => {
  assert.equal(canonical(' ar7k-x92p mq5l '), 'AR7KX92PMQ5L');
  assert.equal(canonical('نوروز'), '');
  assert.equal(canonical('NOROOZ-۱۴۰۵'), 'NOROOZ1405');
  assert.equal(displayForm('norooz ۱۴۰۵'), 'NOROOZ-1405');
});

test('random codes: format, alphabet, uniqueness', () => {
  const seen = new Set();
  for (let i = 0; i < 5000; i++) {
    const c = randomCode(3);
    assert.match(c, /^[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}$/);
    for (const ch of c.replace(/-/g, '')) assert.ok(ALPHABET.includes(ch));
    seen.add(c);
  }
  assert.equal(seen.size, 5000);
  assert.match(randomCode(3, 'ar'), /^AR-/);
});

test('reward validation', () => {
  assert.throws(() => validateRewards([]), RewardError);
  assert.throws(() => validateRewards([{ type: 'money', amount: 0 }]), RewardError);
  assert.throws(() => validateRewards([{ type: 'money', amount: CATALOG.maxMoney + 1 }]), RewardError);
  assert.throws(() => validateRewards([{ type: 'mythic', mode: 'specific', level: 16 }]), RewardError);
  assert.throws(() => validateRewards([{ type: 'upgrade', category: 'wings' }]), RewardError);
  assert.throws(() => validateRewards([{ type: 'upgrade_custom', from: 4, to: 2 }]), RewardError);
  const ok = validateRewards([
    { type: 'money', unlimited: true },
    { type: 'unlock', scope: 'all' },
    { type: 'mythic', mode: 'selected', levels: [5, 1, 5] },
    { type: 'vehicle', mode: 'category', category: 'offroad' },
    { type: 'upgrade', car: 'owned', category: 'nitro', level: 3 },
    { type: 'upgrade_custom', car: 4, category: 'tires', from: 1, to: 4, amount: 1, permanent: false, hours: 48 },
    { type: 'everything_max' },
  ]);
  assert.deepEqual(ok[2].levels, [1, 5]);
  const g = resolveRewards(ok);
  assert.deepEqual(g[0], { g: 'money_unlimited' });
  assert.deepEqual(g[1].ids, [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11]);
  assert.deepEqual(g[2].ids, [14, 18]);
  assert.deepEqual(g[3].ids, [2, 6, 7]);
  assert.deepEqual(g[4], { g: 'upgrade', cars: 'owned', cats: ['nitro'], level: 3 });
  assert.equal(g[5].hours, 48);
  assert.deepEqual(g[6], { g: 'everything_max' });
});

test('random vehicle from category stays inside the category', () => {
  const r = validateRewards([{ type: 'vehicle', mode: 'random_from_category', category: 'muscle' }]);
  for (let i = 0; i < 200; i++) assert.ok([1, 13].includes(resolveRewards(r)[0].ids[0]));
});

test('mystery box: validation and exactly one weighted pick', () => {
  const [m] = validateRewards([{ type: 'mystery', title: 'T', options: [
    { weight: 1, label: 'A', rewards: [{ type: 'money', amount: 10 }] },
    { weight: 999, label: 'B', rewards: [{ type: 'vehicle', mode: 'specific', car: 29 }, { type: 'money', amount: 5 }] }] }]);
  assert.equal(m.options.length, 2);
  let b = 0;
  for (let i = 0; i < 2000; i++) {
    const g = resolveRewards([m]);
    assert.equal(g[0].g, 'mystery');
    if (g[0].pick === 1) { b++; assert.equal(g.length, 3); assert.deepEqual(g[1], { g: 'cars', ids: [29] }); } else assert.equal(g.length, 2);
  }
  assert.ok(b > 1950, 'weights respected');
  assert.throws(() => validateRewards([{ type: 'mystery', options: [{ rewards: [{ type: 'money', amount: 1 }] }] }]), RewardError);
  assert.throws(() => validateRewards([{ type: 'mystery', options: [
    { rewards: [{ type: 'mystery', options: [] }] }, { rewards: [{ type: 'money', amount: 1 }] }] }]), RewardError);
  assert.deepEqual(resolveRewards(validateRewards([{ type: 'message', text: ' hi ' }])), [{ g: 'message', text: 'hi' }]);
});

test('Iranian cars are regular cars outside the mythic id block', () => {
  const ir = CATALOG.cars.filter((c) => c.group === 'iranian').map((c) => c.id);
  assert.deepEqual(ir, [29, 30, 31, 32, 33, 34]);
  const g = resolveRewards(validateRewards([{ type: 'vehicle', mode: 'all' }]));
  for (const id of ir) assert.ok(g[0].ids.includes(id));
  assert.ok(!g[0].ids.some((id) => id >= 14 && id <= 28), 'all regular cars excludes mythic ids');
  assert.throws(() => validateRewards([{ type: 'vehicle', mode: 'specific', car: 35 }]), RewardError);
});
