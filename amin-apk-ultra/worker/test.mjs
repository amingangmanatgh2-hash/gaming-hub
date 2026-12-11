import { test } from 'node:test';
import assert from 'node:assert/strict';
import worker, { RateLimiter } from './index.mjs';

const body = { apk: { bytes: 1, sha256: 'abc' }, device: { sdk: 35 }, findings: [{ code: 'NO_CERT', severity: 'error', message: 'Certificate missing' }] };
const request = (value = body, headers = {}) => new Request('https://example.test/diagnose', {
  method: 'POST', headers: { 'content-type': 'application/json', 'cf-connecting-ip': '192.0.2.1', ...headers }, body: JSON.stringify(value)
});
const limiter = { get: () => ({ fetch: async () => new Response(null, { status: 200 }) }), idFromName: value => value };
const env = {
  AI_ENABLED: 'true', AI_MODEL: 'test-model', RATE_LIMITER: limiter,
  AI: { run: async () => ({ response: JSON.stringify({ summary: 'ترمیم لازم نیست.', recommendations: [{ finding_code: 'NO_CERT', action: 'manual', text: 'با کلید مجاز امضا کنید.' }] }) }) }
};

test('health route reveals configuration but no credentials', async () => {
  const response = await worker.fetch(new Request('https://example.test/health'), env);
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { service: 'amin-apk-ultra-ai', ai_enabled: true, model: 'test-model' });
});
test('rejects unknown paths and methods', async () => {
  assert.equal((await worker.fetch(new Request('https://example.test/other'), env)).status, 404);
  assert.equal((await worker.fetch(new Request('https://example.test/diagnose'), env)).status, 404);
});
test('AI disabled is an explicit error, not simulated success', async () => {
  assert.equal((await worker.fetch(request(), { ...env, AI_ENABLED: 'false' })).status, 503);
});
test('requires JSON content type', async () => {
  assert.equal((await worker.fetch(request(body, { 'content-type': 'text/plain' }), env)).status, 415);
});
test('rejects malformed and excessive metadata', async () => {
  assert.equal((await worker.fetch(request({ findings: 'bad' }), env)).status, 400);
  assert.equal((await worker.fetch(request({ findings: Array(101).fill(body.findings[0]) }), env)).status, 400);
  assert.equal((await worker.fetch(request({ findings: [{ ...body.findings[0], message: 'x'.repeat(501) }] }), env)).status, 400);
});
test('rejects oversized request', async () => {
  const large = { findings: [], payload: 'x'.repeat(33 * 1024) };
  assert.equal((await worker.fetch(request(large), env)).status, 413);
});
test('blocks inference when rate limiter is unconfigured or denies', async () => {
  assert.equal((await worker.fetch(request(), { ...env, RATE_LIMITER: undefined })).status, 503);
  const denied = { get: () => ({ fetch: async () => new Response(null, { status: 429 }) }), idFromName: value => value };
  const response = await worker.fetch(request(), { ...env, RATE_LIMITER: denied });
  assert.equal(response.status, 429);
  assert.equal(response.headers.get('retry-after'), '60');
});
test('returns schema-validated real model output', async () => {
  const response = await worker.fetch(request(), env);
  assert.equal(response.status, 200);
  const data = await response.json();
  assert.equal(data.model, 'test-model');
  assert.equal(data.analysis.recommendations[0].action, 'manual');
});
test('invalid model JSON and unsupported action fail closed', async () => {
  const badJson = await worker.fetch(request(), { ...env, AI: { run: async () => ({ response: 'not JSON' }) } });
  assert.equal(badJson.status, 502);
  const badAction = await worker.fetch(request(), { ...env, AI: { run: async () => ({ response: '{"summary":"x","recommendations":[{"finding_code":"x","action":"execute","text":"x"}]}' }) } });
  assert.equal(badAction.status, 502);
});
test('inference errors are reported without leaking provider details', async () => {
  const response = await worker.fetch(request(), { ...env, AI: { run: async () => { throw new Error('private provider response'); } } });
  assert.equal(response.status, 502);
  assert.deepEqual(await response.json(), { error: 'inference_failed' });
});
test('durable-object limiter counts within a window and resets after a window', async () => {
  const state = new Map();
  const storage = { transaction: callback => callback({ get: async k => state.get(k), put: async (k, v) => state.set(k, v) }), setAlarm: async () => {}, deleteAll: async () => state.clear() };
  const limiterObject = new RateLimiter({ storage });
  const first = await limiterObject.fetch();
  assert.equal(first.status, 200);
  assert.equal((await limiterObject.fetch()).status, 200);
  assert.equal(state.get('window').count, 2);
  await limiterObject.alarm();
  assert.equal(state.size, 0);
});
