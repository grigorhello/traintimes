// Android phones on the alert server (TT-300, D162): registered with their FCM token, sent the iPhone's alerts, departure
// card and "On board?" question through FCM, and left alone while FCM is not set up, with iPhones unchanged.

import assert from 'node:assert/strict';
import { beforeEach, describe, test } from 'node:test';
import { applyRetention, monitor } from '../src/monitor.ts';
import { handleRequest } from '../src/api.ts';
import type { Feed } from '../src/realtime.ts';
import { at, call, FakeApns, FCM_TOKEN, INSTALLATION, memoryD1, saveSampleTimetables, TOKEN } from './support.ts';

const ANDROID = '6f1c2a9e-3b4d-4c5e-9f60-00000000a001';

let db: D1Database;
let apns: FakeApns;
let fcm: FakeApns;
const api = (request: Request) => handleRequest(request, db, at('6:30'));

function register(installation: string, body: Record<string, unknown>) {
  return call(api, 'PUT', `/v1/installations/${installation}`, { timeFormat: '12h', ...body });
}

/** The 7:13 AM from Oakville to Union (LW-1256), as a This-trip alert. */
function saveRule(installation: string) {
  return call(api, 'PUT', `/v1/installations/${installation}/rules/r1`, {
    kind: 'trip',
    tripId: '20261109-LW-1256',
    serviceDate: '20261109',
    line: 'LW',
    scheduledDeparture: new Date(at('7:13')).toISOString(),
    origin: { id: 'OA', name: 'Oakville' },
    destination: { id: 'UN', name: 'Union' },
  });
}

/** The 7:13 running `minutes` late at Oakville, written at `time`. */
function delayFeed(time: string, minutes: number): Feed {
  return {
    timestamp: at(time),
    tripUpdates: [
      { tripId: '20261109-LW-1256', startDate: '20261109', cancelled: false, stopTimeUpdates: [{ stopId: 'OA', relationship: 'scheduled', departure: { delay: minutes * 60 } }] },
    ],
  };
}

const cycle = (time: string, feed: Feed | null, senders: { apns?: FakeApns; fcm?: FakeApns } = { apns, fcm }) =>
  monitor({ db, ...senders, feed: async () => feed, now: at(time) });

const count = async (table: string) => (await db.prepare(`SELECT COUNT(*) AS n FROM ${table}`).first<{ n: number }>())!.n;

beforeEach(async () => {
  db = memoryD1();
  apns = new FakeApns();
  fcm = new FakeApns();
  await saveSampleTimetables(db, ['20261109']);
});

describe('registration', () => {
  test('an Android phone registers its FCM token as it is; an iPhone build leaves platform out', async () => {
    assert.equal((await register(ANDROID, { platform: 'android', deviceToken: FCM_TOKEN, startToken: FCM_TOKEN })).status, 204);
    const row = await db.prepare('SELECT device_token FROM installations WHERE id = ?').bind(ANDROID).first<{ device_token: string }>();
    assert.equal(row!.device_token, FCM_TOKEN, 'Case kept');
    assert.equal((await db.prepare('SELECT token FROM start_tokens').first<{ token: string }>())!.token, FCM_TOKEN);
    assert.equal(await count('android_installations'), 1);

    assert.equal((await register(INSTALLATION, { deviceToken: TOKEN })).status, 204);
    assert.equal(await count('android_installations'), 1, 'An iPhone is not listed');
    // The same installation registering without `platform` is an iPhone build again.
    assert.equal((await register(ANDROID, { deviceToken: 'B'.repeat(64) })).status, 204);
    assert.equal(await count('android_installations'), 0);
  });

  test('rejects a platform it does not know and tokens that are not the platform’s', async () => {
    const field = async (body: Record<string, unknown>) => (await register(ANDROID, body)).json?.field;
    assert.equal(await field({ platform: 'windows', deviceToken: TOKEN }), 'platform');
    assert.equal(await field({ platform: 'android', deviceToken: 'short:token' }), 'deviceToken');
    assert.equal(await field({ platform: 'android', deviceToken: `${FCM_TOKEN} ` }), 'deviceToken');
    assert.equal(await field({ deviceToken: FCM_TOKEN }), 'deviceToken', 'An iPhone sends hex');
    assert.equal(await field({ platform: 'android', deviceToken: FCM_TOKEN, startToken: 'not a token' }), 'startToken');
  });

  test('a card report keeps the FCM token’s case, and deleting the installation forgets the phone', async () => {
    await register(ANDROID, { platform: 'android', deviceToken: FCM_TOKEN });
    const report = await call(api, 'PUT', `/v1/installations/${ANDROID}/activities`, {
      tripId: '20261109-LW-1256', serviceDate: '20261109', originId: 'OA', destinationId: 'UN', token: FCM_TOKEN,
    });
    assert.equal(report.status, 204);
    assert.equal((await db.prepare('SELECT token FROM activities').first<{ token: string }>())!.token, FCM_TOKEN);
    assert.equal((await call(api, 'DELETE', `/v1/installations/${ANDROID}`)).status, 204);
    assert.equal(await count('android_installations'), 0);
  });
});

describe('the minute cycle', () => {
  beforeEach(async () => {
    await register(INSTALLATION, { deviceToken: TOKEN });
    await register(ANDROID, { platform: 'android', deviceToken: FCM_TOKEN });
    assert.equal((await saveRule(INSTALLATION)).status, 200);
    assert.equal((await saveRule(ANDROID)).status, 200);
  });

  test('an Android phone gets the iPhone’s alert, word for word, through FCM; the iPhone’s goes to APNs as before', async () => {
    const sent = await cycle('6:50', delayFeed('6:50', 6));
    assert.equal(sent.length, 2);
    assert.deepEqual(apns.pushes.map((push) => push.token), [TOKEN]);
    assert.deepEqual(fcm.pushes.map((push) => push.token), [FCM_TOKEN]);
    const { token: _i, ...iPhone } = apns.pushes[0];
    const { token: _a, ...android } = fcm.pushes[0];
    assert.deepEqual(android, iPhone);
    assert.equal(android.title, '7:13 AM train delayed 6 min');
  });

  test('while FCM is not set up, Android phones are neither watched nor sent anything, and iPhones carry on', async () => {
    await cycle('6:50', delayFeed('6:50', 6), { apns });
    assert.equal(apns.pushes.length, 1);
    assert.equal(fcm.pushes.length, 0);
    assert.deepEqual((await db.prepare('SELECT installation_id FROM watches').all<{ installation_id: string }>()).results, [{ installation_id: INSTALLATION }]);
    // Once the secret is set, the next cycle sends the Android alert.
    await cycle('6:51', delayFeed('6:51', 6));
    assert.equal(fcm.pushes.length, 1);
    assert.equal(apns.pushes.length, 1, 'Nothing twice to the iPhone');
  });

  test('with no APNs key, Android phones are still sent to', async () => {
    await cycle('6:50', delayFeed('6:50', 6), { fcm });
    assert.equal(fcm.pushes.length, 1);
  });

  test('UNREGISTERED removes the Android installation, as APNs’ 410 does', async () => {
    fcm.result = 'unregistered';
    await cycle('6:50', delayFeed('6:50', 6));
    assert.equal(await db.prepare('SELECT 1 FROM installations WHERE id = ?').bind(ANDROID).first(), null);
    assert.equal(await count('android_installations'), 0);
    assert.equal(apns.pushes.length, 1);
  });

  test('with no card on the phone, the departure question goes to Android as its notification', async () => {
    await cycle('7:14', null);
    const question = fcm.pushes.find((push) => push.category === 'depart.question');
    assert.equal(question?.title, 'On the 7:13 AM train?');
    assert.equal(question?.data.kind, 'departure');
    assert.equal(fcm.activityPushes.length, 0, 'No start token: no card');
  });
});

describe('the departure card', () => {
  beforeEach(async () => {
    await register(ANDROID, { platform: 'android', deviceToken: FCM_TOKEN, startToken: FCM_TOKEN });
    assert.equal((await saveRule(ANDROID)).status, 200);
  });

  test('starts at T−30 at the FCM token, which reaches the card from then on, with its train', async () => {
    await cycle('6:43', null);
    assert.equal(fcm.activityPushes.length, 1);
    const [start] = fcm.activityPushes;
    assert.equal(start.token, FCM_TOKEN);
    assert.equal(start.key, '20261109|20261109-LW-1256|OA|UN');
    assert.equal((start.payload as { aps: { event: string } }).aps.event, 'start');
    assert.equal((await db.prepare('SELECT token FROM activities').first<{ token: string }>())!.token, FCM_TOKEN);

    // No report needed: the next change goes to the same token.
    await cycle('6:51', delayFeed('6:51', 4));
    assert.equal(fcm.activityPushes.length, 2);
    assert.equal((fcm.activityPushes[1].payload as { aps: { event: string } }).aps.event, 'update');
    assert.equal(fcm.activityPushes[1].token, FCM_TOKEN);
    assert.equal(apns.activityPushes.length, 0);
  });

  test('the sweep ends an Android card through FCM, and only while FCM is set up', async () => {
    await cycle('6:43', null);
    assert.equal((await call(api, 'DELETE', `/v1/installations/${ANDROID}/rules/r1`)).status, 204);
    await cycle('6:44', null, { apns });
    assert.equal(await count('activities'), 1, 'Left for when FCM is set up');
    await cycle('6:45', null);
    assert.equal((fcm.activityPushes.at(-1)!.payload as { aps: { event: string } }).aps.event, 'end');
    assert.equal(fcm.activityPushes.at(-1)!.key, '20261109|20261109-LW-1256|OA|UN');
    assert.equal(await count('activities'), 0);
  });

  test('retention forgets an Android phone with its installation', async () => {
    await db.prepare('UPDATE installations SET last_seen = 0').run();
    await db.prepare('DELETE FROM rules').run();
    await applyRetention(db, at('6:50'));
    assert.equal(await count('android_installations'), 0);
  });
});
