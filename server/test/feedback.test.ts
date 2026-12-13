// Feedback and questions from the app (TT-202, D85).

import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { DAILY_CAP, handleFeedback } from '../src/feedback.ts';
import { at, call, memoryD1 } from './support.ts';

let db: D1Database;
const api = (request: Request) => handleFeedback(request, db, at('6:30'));
const message = { kind: 'question', message: '  Does it work on the Kitchener line?  ', email: 'rider@example.com', appVersion: '1.0 (45)', device: 'iPhone18,1', osVersion: '26.1.0' };

beforeEach(() => {
  db = memoryD1();
});

test('stores a message with the app version, device and iOS version', async () => {
  assert.equal((await call(api, 'POST', '/v1/feedback', message)).status, 204);
  const row = await db.prepare('SELECT * FROM feedback').first<Record<string, unknown>>();
  assert.deepEqual(row, {
    id: 1, created_at: at('6:30'), kind: 'question', message: 'Does it work on the Kitchener line?', email: 'rider@example.com',
    app_version: '1.0 (45)', device: 'iPhone18,1', os_version: '26.1.0',
  });
});

test('the email is optional', async () => {
  const { email: _, ...noEmail } = message;
  assert.equal((await call(api, 'POST', '/v1/feedback', { ...noEmail, kind: 'feedback' })).status, 204);
  assert.equal((await db.prepare('SELECT email FROM feedback').first<{ email: null }>())?.email, null);
});

test('rejects a bad message with the field at fault', async () => {
  const bad = async (body: unknown) => (await call(api, 'POST', '/v1/feedback', body)).json?.field;
  assert.equal(await bad({ ...message, kind: 'bug' }), 'kind');
  assert.equal(await bad({ ...message, message: '   ' }), 'message');
  assert.equal(await bad({ ...message, message: 'x'.repeat(2001) }), 'message');
  assert.equal(await bad({ ...message, email: 'not an email' }), 'email');
  assert.equal(await bad({ ...message, device: undefined }), 'device');
  assert.equal(await bad('hello'), 'body');
  assert.equal((await call(api, 'GET', '/v1/feedback')).status, 405);
  assert.equal(await db.prepare('SELECT COUNT(*) AS count FROM feedback').first<{ count: number }>().then((r) => r?.count), 0);
});

test('stops taking messages after the daily cap', async () => {
  for (let i = 0; i < DAILY_CAP; i++) {
    await db.prepare("INSERT INTO feedback (created_at, kind, message, app_version, device, os_version) VALUES (?, 'feedback', 'x', '1', 'd', '26')").bind(at('6:00')).run();
  }
  assert.equal((await call(api, 'POST', '/v1/feedback', message)).status, 429);
});

// traintimes.ca's "Say hello" form (TT-280, D148).
const web = { kind: 'feedback', message: 'Lovely site', appVersion: 'web', device: 'Android', osVersion: 'web' };
const fromSite = (method: string, origin: string, body?: unknown) =>
  api(new Request('https://alerts.traintimes.ca/v1/feedback', {
    method, body: body === undefined ? undefined : JSON.stringify(body), headers: { 'content-type': 'application/json', origin },
  }));

test('answers the website with CORS headers, and no other site', async () => {
  const preflight = await fromSite('OPTIONS', 'https://traintimes.ca');
  assert.equal(preflight.status, 204);
  assert.equal(preflight.headers.get('access-control-allow-origin'), 'https://traintimes.ca');
  assert.equal(preflight.headers.get('access-control-allow-methods'), 'POST');
  assert.equal(preflight.headers.get('access-control-allow-headers'), 'content-type');
  const posted = await fromSite('POST', 'https://www.traintimes.ca', web);
  assert.equal(posted.status, 204);
  assert.equal(posted.headers.get('access-control-allow-origin'), 'https://www.traintimes.ca');
  assert.equal((await fromSite('OPTIONS', 'https://example.com')).headers.get('access-control-allow-origin'), null);
  assert.equal((await fromSite('POST', 'https://example.com', web)).headers.get('access-control-allow-origin'), null);
});

test('the Android tick needs an email and may come with no message', async () => {
  const android = { ...web, kind: 'android', message: '', email: 'rider@example.com' };
  assert.equal((await fromSite('POST', 'https://traintimes.ca', android)).status, 204);
  const row = await db.prepare('SELECT kind, message, email, app_version FROM feedback').first<Record<string, unknown>>();
  assert.deepEqual(row, { kind: 'android', message: '', email: 'rider@example.com', app_version: 'web' });
  const { email: _, ...noEmail } = android;
  const refused = await fromSite('POST', 'https://traintimes.ca', noEmail);
  assert.equal(refused.status, 400);
  assert.equal(((await refused.json()) as { field: string }).field, 'email');
  // "Email me when Train Times is on the App Store" (TT-281, D149) follows the same rule.
  assert.equal((await fromSite('POST', 'https://traintimes.ca', { ...android, kind: 'launch' })).status, 204);
  assert.equal((await fromSite('POST', 'https://traintimes.ca', { ...noEmail, kind: 'launch' })).status, 400);
  assert.equal((await db.prepare("SELECT COUNT(*) AS n FROM feedback WHERE kind = 'launch'").first<{ n: number }>())?.n, 1);
});
