// The FCM HTTP v1 sender (TT-300): its sign-in with the service account, the data messages it sends, and how it reads
// FCM's answers, against a fake FCM.

import assert from 'node:assert/strict';
import { test } from 'node:test';
import type { LiveActivityPush, Push } from '../src/apns.ts';
import { cardData, FcmClient, parseServiceAccount, type ServiceAccount } from '../src/fcm.ts';
import { at, FCM_TOKEN } from './support.ts';

const keys = (await crypto.subtle.generateKey(
  { name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' },
  true,
  ['sign', 'verify'],
)) as CryptoKeyPair;
const pkcs8 = new Uint8Array((await crypto.subtle.exportKey('pkcs8', keys.privateKey)) as ArrayBuffer);
const pem = `-----BEGIN PRIVATE KEY-----\n${btoa(String.fromCharCode(...pkcs8)).replace(/(.{64})/g, '$1\n')}\n-----END PRIVATE KEY-----\n`;
const account: ServiceAccount = {
  project_id: 'traintimes-test',
  client_email: 'push@traintimes-test.iam.gserviceaccount.com',
  private_key: pem,
  token_uri: 'https://oauth2.googleapis.com/token',
};

const push: Push = {
  token: FCM_TOKEN,
  environment: 'production',
  title: '7:32 AM train delayed 9 min',
  body: 'Oakville to Union. Now expected 7:41 AM, as reported at 7:14 AM.',
  expiration: at('9:32'),
  data: { tripId: '20261109-LW-1256', serviceDate: '20261109', originId: 'OA', destinationId: 'UN', kind: 'delay' },
};

interface Sent {
  url: string;
  init: RequestInit;
}

/** A fake Google: the token endpoint answers `access`, FCM answers `answers` in turn (200 when none is left). */
function fakeGoogle(answers: Response[] = [], access: () => Response = () => Response.json({ access_token: 'ya29.first', expires_in: 3599 })) {
  const signIns: Sent[] = [];
  const messages: Sent[] = [];
  const fetchImpl = async (url: RequestInfo | URL, init?: RequestInit) => {
    if (String(url) === account.token_uri) {
      signIns.push({ url: String(url), init: init! });
      return access();
    }
    messages.push({ url: String(url), init: init! });
    return answers.shift() ?? Response.json({ name: 'projects/traintimes-test/messages/1' });
  };
  return { client: new FcmClient(account, fetchImpl as typeof fetch), signIns, messages };
}

const fcmError = (status: number, code: string, message = '') =>
  Response.json(
    { error: { code: status, message, status: code === 'UNREGISTERED' ? 'NOT_FOUND' : code, details: [{ '@type': 'type.googleapis.com/google.firebase.fcm.v1.FcmError', errorCode: code }] } },
    { status },
  );

function decode(part: string): unknown {
  return JSON.parse(atob(part.replace(/-/g, '+').replace(/_/g, '/')));
}

test('signs in with an RS256 JWT Google can verify, and reuses the access token for 55 min', async () => {
  const { client, signIns, messages } = fakeGoogle();
  assert.equal(await client.send(push, at('7:15')), 'sent');
  assert.equal(signIns.length, 1);
  const form = new URLSearchParams(signIns[0].init.body as string);
  assert.equal(form.get('grant_type'), 'urn:ietf:params:oauth:grant-type:jwt-bearer');
  const [header, claims, signature] = form.get('assertion')!.split('.');
  assert.deepEqual(decode(header), { alg: 'RS256', typ: 'JWT' });
  assert.deepEqual(decode(claims), {
    iss: account.client_email,
    scope: 'https://www.googleapis.com/auth/firebase.messaging',
    aud: account.token_uri,
    iat: at('7:15') / 1000,
    exp: at('8:15') / 1000,
  });
  const raw = Uint8Array.from(atob(signature.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0));
  assert.ok(await crypto.subtle.verify('RSASSA-PKCS1-v1_5', keys.publicKey, raw, new TextEncoder().encode(`${header}.${claims}`)));

  assert.equal(await client.send(push, at('8:09')), 'sent');
  assert.equal(signIns.length, 1, 'One sign-in for 55 min');
  assert.equal(await client.send(push, at('8:11')), 'sent');
  assert.equal(signIns.length, 2);
  assert.equal(messages.length, 3);
});

test('sends an alert as a high-priority data message with the iPhone’s words, expiring with it', async () => {
  const { client, messages } = fakeGoogle();
  assert.equal(await client.send({ ...push, category: 'depart.question' }, at('7:15')), 'sent');
  const { url, init } = messages[0];
  assert.equal(url, 'https://fcm.googleapis.com/v1/projects/traintimes-test/messages:send');
  assert.equal((init.headers as Record<string, string>).authorization, 'Bearer ya29.first');
  assert.deepEqual(JSON.parse(init.body as string), {
    message: {
      token: FCM_TOKEN,
      data: {
        type: 'alert',
        title: push.title,
        body: push.body,
        category: 'depart.question',
        tripId: '20261109-LW-1256',
        serviceDate: '20261109',
        originId: 'OA',
        destinationId: 'UN',
        kind: 'delay',
      },
      android: { priority: 'HIGH', ttl: `${(at('9:32') - at('7:15')) / 1000}s` },
    },
  });
});

test('sends a departure card push as data: its train, event, state, times, attributes and alert', async () => {
  const card: LiveActivityPush = {
    token: FCM_TOKEN,
    environment: 'production',
    expiration: at('7:23'),
    key: '20261109|20261109-LW-1256|OA|UN',
    payload: {
      aps: {
        timestamp: at('6:43') / 1000,
        event: 'start',
        'content-state': { phase: 'countingDown', title: '7:13 AM from Oakville', minutes: '30 min' },
        'stale-date': at('7:23') / 1000,
        'attributes-type': 'RideActivityAttributes',
        attributes: { tripId: '20261109-LW-1256', lineCode: 'LW', stopCount: 3 },
        alert: { title: '7:13 AM departs in 30 min', body: '', sound: 'default' },
      },
    },
  };
  assert.deepEqual(cardData(card), {
    type: 'card',
    event: 'start',
    tripId: '20261109-LW-1256',
    serviceDate: '20261109',
    originId: 'OA',
    destinationId: 'UN',
    state: JSON.stringify({ phase: 'countingDown', title: '7:13 AM from Oakville', minutes: '30 min' }),
    timestamp: String(at('6:43') / 1000),
    staleDate: String(at('7:23') / 1000),
    attributes: JSON.stringify({ tripId: '20261109-LW-1256', lineCode: 'LW', stopCount: 3 }),
    title: '7:13 AM departs in 30 min',
    body: '',
  });
  const end = cardData({ ...card, payload: { aps: { timestamp: 1, event: 'end', 'content-state': { phase: 'departed' }, 'dismissal-date': 1 } } });
  assert.deepEqual(Object.keys(end), ['type', 'event', 'tripId', 'serviceDate', 'originId', 'destinationId', 'state', 'timestamp', 'dismissalDate'], 'No alert, no attributes');

  const { client, messages } = fakeGoogle();
  assert.equal(await client.sendLiveActivity(card, at('6:43')), 'sent');
  const message = JSON.parse(messages[0].init.body as string).message;
  assert.deepEqual(message.data, cardData(card));
  assert.deepEqual(message.android, { priority: 'HIGH', ttl: '2400s' });
});

test('reads FCM’s answers: removed app, foreign token, sign-in expired, throttling, outage, network', async () => {
  const answer = async (response: Response) => fakeGoogle([response]).client.send(push, at('7:15'));
  assert.equal(await answer(fcmError(404, 'UNREGISTERED', 'Requested entity was not found.')), 'unregistered');
  assert.equal(await answer(fcmError(403, 'SENDER_ID_MISMATCH', 'SenderId mismatch')), 'badToken');
  assert.equal(await answer(fcmError(400, 'INVALID_ARGUMENT', 'The registration token is not a valid FCM registration token')), 'badToken');
  assert.equal(await answer(fcmError(400, 'INVALID_ARGUMENT', 'Invalid value at message.data')), 'failed');
  assert.equal(await answer(fcmError(429, 'QUOTA_EXCEEDED')), 'retry');
  assert.equal(await answer(fcmError(503, 'UNAVAILABLE')), 'retry');
  assert.equal(await answer(new Response('<html>', { status: 502 })), 'retry');

  // A 401 drops the access token: the next send signs in again.
  const google = fakeGoogle([fcmError(401, 'UNAUTHENTICATED')]);
  assert.equal(await google.client.send(push, at('7:15')), 'retry');
  assert.equal(await google.client.send(push, at('7:16')), 'sent');
  assert.equal(google.signIns.length, 2);

  const offline = new FcmClient(account, (async (url: RequestInfo | URL) => {
    if (String(url) === account.token_uri) return Response.json({ access_token: 'ya29.first', expires_in: 3599 });
    throw new TypeError('network');
  }) as typeof fetch);
  assert.equal(await offline.send(push, at('7:15')), 'retry');
});

test('a failed sign-in answers retry and is not tried again for a minute', async () => {
  const { client, signIns, messages } = fakeGoogle([], () => Response.json({ error: 'invalid_grant' }, { status: 400 }));
  assert.equal(await client.send(push, at('7:15')), 'retry');
  assert.equal(await client.send(push, at('7:15:30')), 'retry');
  assert.equal(signIns.length, 1, 'One sign-in a run at most');
  assert.equal(messages.length, 0);
  await client.send(push, at('7:16'));
  assert.equal(signIns.length, 2);
});

test('reads the secret as a service account key file, and nothing else', () => {
  assert.deepEqual(parseServiceAccount(JSON.stringify({ type: 'service_account', ...account, private_key_id: 'x' })), account);
  const { token_uri: _, ...noUri } = account;
  assert.equal(parseServiceAccount(JSON.stringify(noUri))?.token_uri, 'https://oauth2.googleapis.com/token');
  assert.equal(parseServiceAccount('not json'), null);
  assert.equal(parseServiceAccount(JSON.stringify({ project_id: 'traintimes-test' })), null);
});
