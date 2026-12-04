// The before-departure Live Activity (TT-178, acceptance criterion 1; TT-205's one card): start, update and end payloads at the right times,
// within the send budget, end to end through the API, the timetable and the minute cycle, on the TT-130 sample timetable.

import assert from 'node:assert/strict';
import { beforeEach, describe, test } from 'node:test';
import { cardName, contentState, ECHO_MS, phaseAt, signature, type Departure } from '../src/activity.ts';
import { handleRequest } from '../src/api.ts';
import { ApnsClient } from '../src/apns.ts';
import { MAX_SENDS, monitor } from '../src/monitor.ts';
import type { Feed } from '../src/realtime.ts';
import { at, call, FakeApns, INSTALLATION, memoryD1, saveSampleTimetables, TOKEN } from './support.ts';

const START_TOKEN = 'b'.repeat(160);
const ACTIVITY_TOKEN = 'c'.repeat(160);
/** A second rider on the same train. */
const OTHER = '6f1c2a9e-3b4d-4c5e-9f60-000000000002';

let db: D1Database;
let apns: FakeApns;
const api = (request: Request) => handleRequest(request, db, at('6:30'));

/** Registers with a push-to-start token and arms a This-trip alert on the 7:13 AM from Oakville to Union (LW-1256). */
async function setUp(installation = INSTALLATION, startToken: string | null = START_TOKEN, timeFormat = '12h') {
  const registration = { deviceToken: TOKEN, timeFormat, startToken: startToken ?? undefined };
  assert.equal((await call(api, 'PUT', `/v1/installations/${installation}`, registration)).status, 204);
  assert.equal((await saveRule({}, 'r1', installation)).status, 200);
}

/** Saves the alert on the 7:13 as the app does; `changes` make it paused or repeating. */
function saveRule(changes: Record<string, unknown> = {}, id = 'r1', installation = INSTALLATION) {
  return call(api, 'PUT', `/v1/installations/${installation}/rules/${id}`, {
    kind: 'trip',
    tripId: '20261109-LW-1256',
    serviceDate: '20261109',
    line: 'LW',
    scheduledDeparture: new Date(at('7:13')).toISOString(),
    origin: { id: 'OA', name: 'Oakville GO' },
    destination: { id: 'UN', name: 'Union Station GO' },
    ...changes,
  });
}

/** The bell turned off, or Remove alert. */
const deleteRule = (id = 'r1', installation = INSTALLATION) => call(api, 'DELETE', `/v1/installations/${installation}/rules/${id}`);

/** The app reports the activity's update token, or that its ride took the activity over. */
function report(body: Record<string, unknown>, installation = INSTALLATION) {
  return call(api, 'PUT', `/v1/installations/${installation}/activities`, {
    tripId: '20261109-LW-1256',
    serviceDate: '20261109',
    originId: 'OA',
    destinationId: 'UN',
    ...body,
  });
}

/** One cycle at `time`; returns the Live Activity pushes sent, as their `aps`. */
async function cycle(time: string, feed: Feed | null = null): Promise<any[]> {
  const before = apns.activityPushes.length;
  await monitor({ db, apns, feed: async () => feed, now: at(time) });
  return apns.activityPushes.slice(before).map((push) => (push.payload as { aps: unknown }).aps);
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

beforeEach(async () => {
  db = memoryD1();
  apns = new FakeApns();
  await saveSampleTimetables(db, ['20261109']);
});

describe('the activity, at the right times', () => {
  test('starts once at T−30 with the alert, updates on a change, asks once the train left, ends 10 min later', async () => {
    await setUp();
    assert.deepEqual(await cycle('6:42:30'), [], 'Not before its window');

    const [start] = await cycle('6:43:00');
    assert.equal(start.event, 'start');
    assert.equal(start['attributes-type'], 'RideActivityAttributes');
    assert.deepEqual(start.attributes, {
      tripId: '20261109-LW-1256',
      serviceDate: 20261109,
      originId: 'OA',
      destinationId: 'UN',
      lineCode: 'LW',
      lineColorHex: '#8B1A31',
      destinationName: 'Union Station',
      stopCount: 3,
    });
    assert.deepEqual(start.alert, { title: '7:13 AM departs in 30 min', body: '', sound: 'default' });
    assert.deepEqual(start['content-state'], {
      phase: 'countingDown',
      title: '7:13 AM from Oakville',
      station: 'Oakville',
      countdownEnd: at('7:13') / 1000,
      minutes: '30 min',
      now: '',
      label: 'Platform',
      late: false,
      position: 0,
      isClose: false,
      updated: 'Updated 6:43 AM',
    });
    assert.equal(start['stale-date'], at('7:23') / 1000, 'Stale, and ended by the app, 10 min after it left');
    assert.equal(start.timestamp, at('6:43') / 1000);
    assert.equal(apns.activityPushes[0].token, START_TOKEN);
    assert.equal(apns.pushes.length, 0, 'No alert notification for an on-time train');

    assert.deepEqual(await cycle('6:44:00'), [], 'Sent once');
    // Until the app reports the activity's update token, nothing can reach it.
    assert.deepEqual(await cycle('6:50:00', delayFeed('6:50', 4)), []);
    assert.equal((await report({ token: ACTIVITY_TOKEN })).status, 204);

    const [delayed] = await cycle('6:51:00', delayFeed('6:51', 4));
    assert.equal(delayed.event, 'update');
    assert.equal(apns.activityPushes.at(-1)!.token, ACTIVITY_TOKEN);
    assert.equal(delayed['content-state'].title, '7:17 AM from Oakville', 'The expected time');
    assert.equal(delayed['content-state'].delay, '4 min late');
    assert.equal(delayed['content-state'].late, true);
    assert.equal(delayed['content-state'].countdownEnd, at('7:17') / 1000);
    assert.equal(delayed['content-state'].minutes, '26 min');
    assert.equal(delayed['stale-date'], at('7:27') / 1000);
    // Whole minutes, no seconds (TT-219): each new minute sends an update, the same look nothing.
    const [minute] = await cycle('6:52:00', delayFeed('6:52', 4));
    assert.equal(minute.event, 'update');
    assert.equal(minute['content-state'].minutes, '25 min');
    assert.deepEqual(await cycle('6:52:00', delayFeed('6:52', 4)), [], 'The same look sends nothing');

    const [boarding] = await cycle('7:15:30', delayFeed('7:15', 4));
    assert.equal(boarding['content-state'].phase, 'boarding');
    assert.equal(boarding['content-state'].title, '7:17 AM from Oakville', 'TT-272: the same line while boarding');
    assert.equal(boarding['content-state'].label, 'Boarding');
    assert.equal(boarding['content-state'].isClose, true);
    assert.equal(boarding['content-state'].delay, '4 min late');
    assert.equal(boarding['content-state'].minutes, '1 min');

    // TT-231: the train has left, so the card asks "On board?", with an alert; no notification as well.
    const asked = await cycle('7:17:30', delayFeed('7:17', 4));
    const [asking, again] = asked;
    assert.equal(asked.length, 2, 'Sent twice, for two buzzes (TT-245)');
    assert.deepEqual(again['content-state'], asking['content-state'], 'The same card');
    assert.deepEqual(again.alert, asking.alert, 'With its alert again');
    assert.ok(again.timestamp > asking.timestamp, 'A later timestamp, or iOS skips it');
    assert.equal(apns.activityPushes.at(-1)!.token, ACTIVITY_TOKEN);
    assert.equal(asking.event, 'update');
    assert.equal(asking['content-state'].phase, 'departed', 'A phase every app build reads');
    assert.equal(asking['content-state'].asks, true);
    assert.equal(asking['content-state'].title, '7:17 AM departed');
    assert.equal(asking['content-state'].label, '', 'Nothing at the right');
    assert.equal(asking['content-state'].countdownEnd, undefined);
    assert.equal(asking['content-state'].minutes, undefined);
    assert.equal(asking['content-state'].delay, undefined);
    assert.equal(asking['content-state'].late, false);
    assert.deepEqual(asking.alert, { title: 'On the 7:13 AM train?', body: '', sound: 'default' }, 'Lights the screen and buzzes');
    assert.equal(asking['stale-date'], at('7:27') / 1000);
    assert.equal(apns.pushes.filter((push) => push.category === 'depart.question').length, 0, 'With a card, no notification');

    assert.deepEqual(await cycle('7:20:00', delayFeed('7:20', 4)), [], 'Asked once');
    const [end] = await cycle('7:27:00', delayFeed('7:27', 4));
    assert.equal(end.event, 'end', 'No answer: gone 10 min after it left');
    assert.equal(end['content-state'].asks, undefined, 'Its last look is Departed, no question');
    assert.equal(end['dismissal-date'], at('7:27') / 1000);
    assert.deepEqual(await cycle('7:28:00', delayFeed('7:28', 4)), [], 'Ended once');
  });

  test('two buzzes (TT-245): the question goes again ECHO_MS after the cycle’s other pushes; the notification goes once', async () => {
    await setUp();
    await setUp(OTHER);
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    await report({ token: ACTIVITY_TOKEN }, OTHER);
    const before = apns.activityPushes.length;
    const waits: { ms: number; sent: number }[] = [];
    await monitor({ db, apns, feed: async () => null, now: at('7:13:30'), wait: async (ms) => void waits.push({ ms, sent: apns.activityPushes.length - before }) });
    assert.deepEqual(waits, [{ ms: ECHO_MS, sent: 2 }], 'One wait, after both riders’ questions');
    const pushes = apns.activityPushes.slice(before).map((push) => (push.payload as { aps: any }).aps);
    assert.equal(pushes.length, 4);
    assert.ok(pushes.every((aps) => aps['content-state'].asks && aps.alert?.title === 'On the 7:13 AM train?'));
    assert.equal(pushes[2].timestamp, Math.floor((at('7:13:30') + ECHO_MS) / 1000));

    // No card: the notification stands in, once.
    db = memoryD1();
    apns = new FakeApns();
    await saveSampleTimetables(db, ['20261109']);
    await setUp(INSTALLATION, null);
    await cycle('7:13:30');
    assert.equal(apns.pushes.filter((push) => push.category === 'depart.question').length, 1);
    assert.equal(apns.activityPushes.length, 0);
  });

  test('No on the card: nothing more is sent, no notification', async () => {
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    const [asking] = await cycle('7:13:30');
    assert.equal(asking['content-state'].asks, true);
    assert.equal((await report({ handedOff: true })).status, 204, 'The app reports the No as it reports a hand-off');
    assert.deepEqual(await cycle('7:23:00'), [], 'No end push: the intent ended it');
    assert.equal(apns.pushes.length, 0);
  });

  test('the app was in front as the train left: the question comes with no alert and no notification, and still ends', async () => {
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    assert.equal((await report({ asked: true })).status, 204);
    const [boarding] = await cycle('7:11:30');
    assert.equal(boarding['content-state'].phase, 'boarding', 'Updates go on');
    const silent = await cycle('7:13:30');
    const [asking] = silent;
    assert.equal(asking['content-state'].asks, true);
    assert.equal(asking.alert, undefined, 'Silent');
    assert.equal(silent.length, 1, 'Once: a silent question gets no second push');
    assert.equal(apns.pushes.length, 0);
    const [end] = await cycle('7:23:00');
    assert.equal(end.event, 'end');

    // With no card either, nothing is sent at all.
    db = memoryD1();
    apns = new FakeApns();
    await saveSampleTimetables(db, ['20261109']);
    await setUp(INSTALLATION, null);
    await report({ asked: true });
    assert.deepEqual(await cycle('7:13:30'), []);
    assert.equal(apns.pushes.length, 0);
  });

  test('no card (no push-to-start token): the question goes once as a notification', async () => {
    await setUp(INSTALLATION, null);
    assert.deepEqual(await cycle('6:43:00'), []);
    assert.deepEqual(await cycle('7:12:59'), []);
    assert.equal(apns.pushes.length, 0, 'Not before it leaves');
    await cycle('7:13:00');
    assert.equal(apns.pushes.length, 1);
    const push = apns.pushes[0];
    assert.equal(push.title, 'On the 7:13 AM train?');
    assert.equal(push.body, '');
    assert.equal(push.category, 'depart.question');
    assert.deepEqual(push.data, { tripId: '20261109-LW-1256', serviceDate: '20261109', originId: 'OA', destinationId: 'UN', kind: 'departure' });
    assert.equal(push.expiration, at('7:23'), 'Gone with the question');
    await cycle('7:14:00');
    assert.equal(apns.pushes.length, 1, 'Once');
  });

  test('a card the server cannot reach (no update token): the question goes as a notification', async () => {
    await setUp();
    await cycle('6:43:00');
    assert.deepEqual(await cycle('7:13:30'), []);
    assert.equal(apns.pushes.length, 1);
    assert.equal(apns.pushes[0].category, 'depart.question');
    await cycle('7:14:30');
    assert.equal(apns.pushes.length, 1);
  });

  test('the app’s ride took it over: nothing more is sent', async () => {
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    assert.equal((await report({ handedOff: true })).status, 204);
    assert.deepEqual(await cycle('7:11:30'), [], 'No Boarding now');
    assert.deepEqual(await cycle('7:15:30'), [], 'No question');
    assert.deepEqual(await cycle('7:23:30'), [], 'No end');
    assert.equal(apns.pushes.length, 0);
    const row = await db.prepare('SELECT token, state FROM activities').first();
    assert.deepEqual(row, { token: ACTIVITY_TOKEN, state: 'handedOff' }, 'Reporting the hand-off keeps the token');
  });

  test('an activity the app started is not started again; its updates follow once the token is in', async () => {
    await setUp();
    assert.equal((await report({})).status, 204, 'The app in front started it at T−30');
    assert.deepEqual(await cycle('6:43:00'), []);
    await report({ token: ACTIVITY_TOKEN });
    const [first] = await cycle('6:44:00');
    assert.equal(first.event, 'update', 'Its first look from the server');
    assert.equal(first['content-state'].minutes, '29 min');
    const [next] = await cycle('6:45:00');
    assert.equal(next['content-state'].minutes, '28 min', 'The next minute');
    assert.deepEqual(await cycle('6:45:00'), []);
  });

  test('no push-to-start token (iOS 17.0 and 17.1, or not yet sent): no activity starts', async () => {
    await setUp(INSTALLATION, null);
    assert.deepEqual(await cycle('6:43:00'), []);
    assert.equal((await db.prepare('SELECT COUNT(*) AS n FROM activities').first<{ n: number }>())!.n, 0);
  });

  test('a cancelled train never starts, and a started one ends at once', async () => {
    await setUp();
    const cancelled: Feed = { timestamp: at('6:43'), tripUpdates: [{ tripId: '20261109-LW-1256', startDate: '20261109', cancelled: true, stopTimeUpdates: [] }] };
    assert.deepEqual(await cycle('6:43:00', cancelled), []);
    await cycle('6:44:00');
    await report({ token: ACTIVITY_TOKEN });
    const [end] = await cycle('6:50:00', { ...cancelled, timestamp: at('6:50') });
    assert.equal(end.event, 'end');
  });

  test('a start that fails for a while is tried again; a dead push-to-start token is dropped', async () => {
    await setUp();
    apns.answers.push('retry');
    await cycle('6:43:00');
    const [again] = await cycle('6:44:00');
    assert.equal(again.event, 'start');

    db = memoryD1();
    await saveSampleTimetables(db, ['20261109']);
    await setUp();
    apns.answers.push('badToken');
    await cycle('6:43:00');
    assert.equal(await db.prepare('SELECT token FROM start_tokens').first(), null);
    assert.deepEqual(await cycle('6:44:00'), []);
  });

  test('stays inside the cycle’s APNs calls: the rest start the next minute', async () => {
    const riders = Array.from({ length: MAX_SENDS + 5 }, (_, i) => `6f1c2a9e-3b4d-4c5e-9f60-${String(i).padStart(12, '0')}`);
    for (const rider of riders) await setUp(rider);
    assert.equal((await cycle('6:43:00')).length, MAX_SENDS);
    assert.equal((await cycle('6:44:00')).length, 5);
    assert.equal((await cycle('6:45:00')).length, 0);
  });

  test('times in 24-hour format when the app uses it', async () => {
    await setUp(INSTALLATION, START_TOKEN, '24h');
    const [start] = await cycle('6:43:00');
    assert.equal(start.alert.title, '07:13 departs in 30 min');
    assert.equal(start['content-state'].title, '07:13 from Oakville');
  });
});

describe('time to board, three buzzes (TT-247)', () => {
  const BOARD_ALERT = { title: 'Time to board the 7:13 AM train', body: '', sound: 'default' };

  /** One cycle at `time` that records its waits; returns the Live Activity pushes sent, as their `aps`. */
  async function timedCycle(time: string, feed: Feed | null = null) {
    const before = apns.activityPushes.length;
    const waits: number[] = [];
    await monitor({ db, apns, feed: async () => feed, now: at(time), wait: async (ms) => void waits.push(ms) });
    return { pushes: apns.activityPushes.slice(before).map((push) => (push.payload as { aps: any }).aps), waits };
  }

  /** The 7:13's card started at T−30 by the server, with its update token in. */
  async function started() {
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
  }

  test('nothing places the train: at the 5 min mark, three times 1.5 s apart; Boarding now by the clock and the question come as before', async () => {
    await started();
    const [six] = await cycle('7:06:30');
    assert.equal(six['content-state'].minutes, '6 min');
    assert.equal(six.alert, undefined, 'Not before the card reads 5 min');

    const { pushes, waits } = await timedCycle('7:07:30');
    assert.equal(pushes.length, 3, 'Three buzzes');
    assert.deepEqual(waits, [ECHO_MS, ECHO_MS]);
    for (const aps of pushes) {
      assert.deepEqual(aps.alert, BOARD_ALERT);
      assert.equal(aps['content-state'].minutes, '5 min');
      assert.equal(aps['content-state'].phase, 'countingDown', 'The card itself is as before');
    }
    assert.deepEqual(
      pushes.map((aps) => aps.timestamp),
      [at('7:07:30'), at('7:07:30') + ECHO_MS, at('7:07:30') + 2 * ECHO_MS].map((ms) => Math.floor(ms / 1000)),
      'Each later than the one before, or iOS skips it',
    );

    const [clock] = await cycle('7:11:30');
    assert.equal(clock['content-state'].phase, 'boarding');
    assert.equal(clock.alert, undefined, 'Boarding now by the clock is not a second time to board');
    const question = await cycle('7:13:30');
    assert.equal(question.length, 2, '"On board?" keeps its two');
    assert.equal(question[0].alert.title, 'On the 7:13 AM train?');
  });

  test('once: a delay that moves the train back past 5 min, and its new 5 min mark, send no alert', async () => {
    await started();
    assert.equal((await cycle('7:07:30')).length, 3);
    const later = await cycle('7:08:30', delayFeed('7:08', 10));
    assert.equal(later.length, 1);
    assert.equal(later[0]['content-state'].minutes, '14 min');
    assert.equal(later[0].alert, undefined);
    const again = await cycle('7:17:30', delayFeed('7:17', 10));
    assert.equal(again.length, 1);
    assert.equal(again[0]['content-state'].minutes, '5 min');
    assert.equal(again[0].alert, undefined);
  });

  test('a card first seen inside time to board does not buzz: the rider just set the alert', async () => {
    // The server starts it 4 min before: its start's own alert stands in.
    await setUp();
    const [start] = await cycle('7:09:00');
    assert.equal(start.event, 'start');
    await report({ token: ACTIVITY_TOKEN });
    const after = await cycle('7:10:00');
    assert.equal(after.length, 1);
    assert.equal(after[0].alert, undefined);

    // The app started it (no push-to-start token): the first cycle that follows it marks it with no alert.
    db = memoryD1();
    apns = new FakeApns();
    await saveSampleTimetables(db, ['20261109']);
    await setUp(INSTALLATION, null);
    await report({ token: ACTIVITY_TOKEN });
    const first = await cycle('7:09:00');
    assert.equal(first.length, 1);
    assert.equal(first[0].alert, undefined);
    assert.equal((await cycle('7:10:00'))[0].alert, undefined);
  });

  test('a hold on the question (TT-242) leaves time to board its three buzzes; the question stays silent', async () => {
    await started();
    await report({ token: ACTIVITY_TOKEN, holds: true });
    const board = await cycle('7:07:30');
    assert.equal(board.length, 3);
    assert.deepEqual(board[0].alert, BOARD_ALERT);
    const question = await cycle('7:13:30');
    assert.equal(question.length, 1);
    assert.equal(question[0].alert, undefined);
  });
});

describe('a card whose alert is gone (TT-240)', () => {
  const OTHER_TOKEN = 'd'.repeat(160);
  const rows = () => db.prepare('SELECT COUNT(*) AS n FROM activities').first<{ n: number }>().then((row) => row!.n);

  /** The server's card for the 7:13 is up, its token is in and a cycle has updated it. */
  async function cardUp() {
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    assert.equal((await cycle('6:44:00'))[0].event, 'update');
  }

  test('the alert removed: the card ends within a cycle, once, and its row goes', async () => {
    await cardUp();
    assert.equal((await deleteRule()).status, 204);
    const [end] = await cycle('6:45:00');
    assert.equal(end.event, 'end', 'No rule watches the train, so no cycle would update the card again');
    assert.equal(apns.activityPushes.at(-1)!.token, ACTIVITY_TOKEN);
    assert.equal(end['dismissal-date'], at('6:45') / 1000, 'It leaves the Lock Screen now');
    assert.equal(end['content-state'].phase, 'departed');
    assert.equal(end['content-state'].title, '7:13 AM from Oakville', 'The line it last showed');
    assert.equal(await rows(), 0);
    assert.deepEqual(await cycle('6:46:00'), [], 'Ended once');
    assert.equal(apns.pushes.length, 0, 'No notification');
  });

  test('the alert switched off (paused): the same end', async () => {
    await cardUp();
    assert.equal((await saveRule({ paused: true })).status, 200);
    const [end] = await cycle('6:45:00');
    assert.equal(end.event, 'end');
    assert.equal(await rows(), 0);
    assert.deepEqual(await cycle('6:46:00'), []);
  });

  test('switched on again inside its window: a fresh card starts and is followed', async () => {
    await cardUp();
    await deleteRule();
    await cycle('6:45:00');
    assert.equal((await saveRule()).status, 200, 'Undo, or the bell again');
    const [start] = await cycle('6:46:00');
    assert.equal(start.event, 'start');
    assert.equal(start['content-state'].minutes, '27 min');
    await report({ token: OTHER_TOKEN });
    const [update] = await cycle('6:47:00');
    assert.equal(update.event, 'update');
    assert.equal(apns.activityPushes.at(-1)!.token, OTHER_TOKEN);
  });

  test('Undo before the next cycle: the card the app started again takes the row over, and nothing ends', async () => {
    await cardUp();
    await deleteRule();
    await saveRule();
    await report({ token: OTHER_TOKEN });
    const [update] = await cycle('6:45:00');
    assert.equal(update.event, 'update');
    assert.equal(apns.activityPushes.at(-1)!.token, OTHER_TOKEN);
  });

  test('a train another alert still covers keeps its updates', async () => {
    await cardUp();
    // A Repeat alert for the same usual train on Mondays: the two share one watch.
    assert.equal((await saveRule({ kind: 'repeat', weekdays: [1] }, 'r2')).status, 200);
    await deleteRule('r1');
    const [update] = await cycle('6:45:00');
    assert.equal(update.event, 'update');
    assert.equal(update['content-state'].minutes, '28 min');
    assert.equal(await rows(), 1);
  });

  test('a card the app started and no cycle followed yet (bell on and off within the minute) ends too', async () => {
    await setUp();
    await report({});
    await report({ token: ACTIVITY_TOKEN });
    await deleteRule();
    const [end] = await cycle('6:45:00');
    assert.equal(end.event, 'end');
    assert.equal(end['content-state'].phase, 'departed');
    assert.equal(await rows(), 0);
  });

  test('cards no rule here ever watched are left alone: the demo departure, another route’s', async () => {
    await setUp();
    const demo = { tripId: 'DEMO-LW-1713', originId: 'UN', destinationId: 'CL', token: OTHER_TOKEN };
    assert.equal((await report(demo)).status, 204);
    assert.deepEqual(await cycle('6:30:00'), [], 'Reported by the app, never followed by a cycle');
    // Removing the alert on the 7:13 from Oakville releases only cards between its stations.
    await deleteRule();
    assert.deepEqual(await cycle('6:45:00'), []);
    assert.equal(await rows(), 1);
  });

  test('a card the ride took over, or answered No, is left alone', async () => {
    await cardUp();
    await report({ handedOff: true });
    await deleteRule();
    assert.deepEqual(await cycle('6:45:00'), [], 'It is the ride’s card now');
    assert.deepEqual(await db.prepare('SELECT token, state FROM activities').first(), { token: ACTIVITY_TOKEN, state: 'handedOff' });
  });

  test('an end APNs cannot take for a while is sent again the next minute', async () => {
    await cardUp();
    await deleteRule();
    apns.answers.push('retry');
    assert.equal((await cycle('6:45:00'))[0].event, 'end');
    assert.equal(await rows(), 1, 'Kept for the next cycle');
    assert.equal((await cycle('6:46:00'))[0].event, 'end');
    assert.equal(await rows(), 0);
  });

  test('the ends stay inside the cycle’s APNs calls', async () => {
    const riders = Array.from({ length: MAX_SENDS + 3 }, (_, i) => `6f1c2a9e-3b4d-4c5e-9f60-${String(i).padStart(12, '0')}`);
    for (const rider of riders) await setUp(rider);
    await cycle('6:43:00');
    await cycle('6:44:00');
    for (const rider of riders) {
      await report({ token: ACTIVITY_TOKEN }, rider);
      await deleteRule('r1', rider);
    }
    assert.equal((await cycle('6:45:00')).length, MAX_SENDS);
    assert.equal((await cycle('6:46:00')).length, 3);
    assert.equal((await cycle('6:47:00')).length, 0);
  });

  test('an ended card stays ended, until the app reports another token for the train', async () => {
    await cardUp();
    // APNs says the card is gone (swiped away, or the app ended it): the server stops.
    apns.answers.push('unregistered');
    await cycle('6:45:00');
    assert.deepEqual(await cycle('6:46:00'), []);
    await report({ token: ACTIVITY_TOKEN });
    assert.deepEqual(await cycle('6:47:00'), [], 'The same token: the same card, still gone');
    // The alert was switched on again and the app started a new card: it gets the server's updates.
    await report({ token: OTHER_TOKEN });
    const [update] = await cycle('6:48:00');
    assert.equal(update.event, 'update');
    assert.equal(apns.activityPushes.at(-1)!.token, OTHER_TOKEN);
  });

  // The app ends the card at the tap and says so (`removed`): the server must neither follow the ended card nor start
  // another while the rule's own DELETE or paused save is on its way, and must start a fresh one when the rule comes back.
  const activity = () => db.prepare('SELECT token, state FROM activities').first();

  test('the app ended the card: nothing follows it, before or after the rule’s DELETE arrives', async () => {
    await cardUp();
    assert.equal((await report({ removed: true })).status, 204);
    assert.deepEqual(await activity(), { token: null, state: 'removed' });
    assert.deepEqual(await cycle('6:45:00'), [], 'The rule is still on here: no update to the ended card, no new card');
    await deleteRule();
    assert.deepEqual(await cycle('6:46:00'), [], 'And no end: the app ended it');
    assert.equal(apns.pushes.length, 0, 'No notification');
  });

  test('Undo after the app ended the card: a fresh card starts at the next cycle and is followed', async () => {
    await cardUp();
    await report({ removed: true });
    await deleteRule();
    assert.equal((await saveRule()).status, 200, 'Undo');
    assert.equal(await rows(), 0, 'The removed card is forgotten');
    const [start] = await cycle('6:45:00');
    assert.equal(start.event, 'start');
    assert.equal(apns.activityPushes.at(-1)!.token, START_TOKEN);
    await report({ token: OTHER_TOKEN });
    const [update] = await cycle('6:46:00');
    assert.equal(update.event, 'update');
    assert.equal(apns.activityPushes.at(-1)!.token, OTHER_TOKEN);
  });

  test('switched off and on again in the Alerts tab: the same fresh card', async () => {
    await cardUp();
    await report({ removed: true });
    assert.equal((await saveRule({ paused: true })).status, 200);
    assert.deepEqual(await cycle('6:45:00'), []);
    assert.deepEqual(await activity(), { token: null, state: 'removed' }, 'A paused save keeps it');
    await saveRule();
    assert.equal((await cycle('6:46:00'))[0].event, 'start');
  });

  test('another alert saved on the route while the removed one’s DELETE is on its way does not bring its card back', async () => {
    await cardUp();
    await report({ removed: true });
    // The bell on the 7:43 from Oakville, before the 7:13's DELETE arrives (or while it waits to be sent again).
    const later = { tripId: '20261109-LW-1258', scheduledDeparture: new Date(at('7:43')).toISOString() };
    assert.equal((await saveRule(later, 'r3')).status, 200);
    assert.deepEqual(await cycle('6:45:00'), [], 'No start, and no alert, for the 7:13');
    assert.deepEqual(await activity(), { token: null, state: 'removed' });
  });

  test('a card the app starts again itself takes the removed row back', async () => {
    await cardUp();
    await report({ removed: true });
    await report({});
    await report({ token: OTHER_TOKEN });
    assert.deepEqual(await activity(), { token: OTHER_TOKEN, state: 'started' });
    const [update] = await cycle('6:45:00');
    assert.equal(update.event, 'update', 'Its own card: no second start');
    assert.equal(apns.activityPushes.at(-1)!.token, OTHER_TOKEN);
  });

  test('a removed report leaves a card the ride took over as it is', async () => {
    await cardUp();
    await report({ handedOff: true });
    await report({ removed: true });
    assert.deepEqual(await activity(), { token: ACTIVITY_TOKEN, state: 'handedOff' });
    assert.equal((await report({ removed: 'yes' })).status, 400);
  });
});

describe('a card a ride ended (TT-269)', () => {
  const OTHER_TOKEN = 'd'.repeat(160);
  const questions = () => apns.pushes.filter((push) => push.category === 'depart.question').length;
  const activity = () => db.prepare('SELECT token, state FROM activities').first<{ token: string | null; state: string }>();
  const rows = () => db.prepare('SELECT COUNT(*) AS n FROM activities').first<{ n: number }>().then((row) => row!.n);

  /** The server's card for the 7:13 is up and followed, as in TT-240's tests; then a ride on another train ends it. */
  async function cardUp(startToken: string | null = START_TOKEN) {
    await setUp(INSTALLATION, startToken);
    if (startToken) assert.equal((await cycle('6:43:00'))[0].event, 'start');
    else await report({});
    await report({ token: ACTIVITY_TOKEN });
    assert.equal((await cycle('6:44:00'))[0].event, 'update');
  }

  test('the ride is over before the train leaves: a fresh card starts at the next cycle and is followed', async () => {
    await cardUp();
    assert.equal((await report({ restart: true })).status, 204);
    assert.deepEqual(await activity(), { token: null, state: 'restart' }, 'Nothing pushes to the ended card any more');
    const [start] = await cycle('6:51:00');
    assert.equal(start.event, 'start');
    assert.equal(start['content-state'].minutes, '22 min');
    assert.equal(apns.activityPushes.at(-1)!.token, START_TOKEN);
    assert.deepEqual(await activity(), { token: null, state: 'started' });
    assert.deepEqual(await cycle('6:52:00'), [], 'Started once');
    await report({ token: OTHER_TOKEN });
    const [update] = await cycle('6:53:00');
    assert.equal(update.event, 'update');
    assert.equal(apns.activityPushes.at(-1)!.token, OTHER_TOKEN);
    const [asking] = await cycle('7:13:30');
    assert.equal(asking['content-state'].phase, 'departed', 'Its question, on the new card');
    assert.equal(questions(), 0);
  });

  test('the train left while the ride ran: no card, no question, and nothing after', async () => {
    await cardUp();
    await report({ restart: true });
    assert.deepEqual(await cycle('7:14:30'), [], 'No start and no question on a card');
    assert.equal(questions(), 0, 'No notification: the rider was on another train');
    assert.deepEqual(await activity(), { token: null, state: 'ended' });
    assert.deepEqual(await cycle('7:15:30'), []);
    assert.deepEqual(await cycle('7:23:30'), []);
    assert.equal(apns.pushes.length, 0);
  });

  test('with no push-to-start token: no card can start, so the question goes as the notification once it leaves', async () => {
    await cardUp(null);
    await report({ restart: true });
    assert.deepEqual(await cycle('6:51:00'), []);
    assert.equal(await rows(), 0, 'A train with no card again');
    assert.deepEqual(await cycle('7:13:30'), []);
    assert.equal(questions(), 1);
  });

  test('a card the app starts again itself takes the row back: no second start', async () => {
    await cardUp();
    await report({ restart: true });
    await report({});
    await report({ token: OTHER_TOKEN });
    assert.deepEqual(await activity(), { token: OTHER_TOKEN, state: 'started' });
    const [update] = await cycle('6:51:00');
    assert.equal(update.event, 'update');
    assert.equal(apns.activityPushes.at(-1)!.token, OTHER_TOKEN);
  });

  test('a hold or a silent question that brings no card keeps the restart', async () => {
    await cardUp();
    await report({ restart: true });
    await report({ holds: true });
    await report({ asked: true });
    assert.deepEqual(await activity(), { token: null, state: 'restart' });
    assert.equal((await cycle('6:51:00'))[0].event, 'start');
  });

  test("the app's own start takes the row back before its token arrives, so no second card starts", async () => {
    await cardUp();
    await report({ restart: true });
    await report({});
    assert.deepEqual(await activity(), { token: null, state: 'started' });
    assert.deepEqual(await cycle('6:51:00'), []);
    await report({ holds: true });
    assert.deepEqual(await activity(), { token: null, state: 'holding' });
  });

  test('a card APNs already refused starts again too', async () => {
    await cardUp();
    await db.prepare(`UPDATE activities SET state = 'ended'`).run();
    await report({ restart: true });
    assert.equal((await cycle('6:51:00'))[0].event, 'start');
  });

  test('never makes a row, and leaves handed-off, removed and notified cards as they are', async () => {
    await setUp();
    await report({ restart: true });
    assert.equal(await rows(), 0, 'No row with no token, which would keep the server from starting the card');
    assert.equal((await cycle('6:43:00'))[0].event, 'start', 'The usual start at T−30');
    await report({ token: ACTIVITY_TOKEN });
    await report({ handedOff: true });
    await report({ restart: true });
    assert.deepEqual(await activity(), { token: ACTIVITY_TOKEN, state: 'handedOff' });
    for (const state of ['removed', 'notified']) {
      await db.prepare('UPDATE activities SET state = ?').bind(state).run();
      await report({ restart: true });
      assert.equal((await activity())!.state, state);
    }
    assert.equal((await report({ restart: 'yes' })).status, 400);
  });
});

describe('the hold while the app decides (TT-242)', () => {
  const ASK_ALERT = { title: 'On the 7:13 AM train?', body: '', sound: 'default' };
  /** The 7:13's question, as stored once it asked, and with the question's mark taken off. */
  const ASKED = 'departed|7:13 AM departed||||asks';
  const RELEASED = 'departed|7:13 AM departed|||';
  const activity = () => db.prepare('SELECT token, state, shown FROM activities').first<{ token: string | null; state: string; shown: string | null }>();
  const stateOf = async () => (await activity())?.state;
  const rows = () => db.prepare('SELECT COUNT(*) AS n FROM activities').first<{ n: number }>().then((row) => row!.n);
  const questions = () => apns.pushes.filter((push) => push.category === 'depart.question').length;

  /** The server's card for the 7:13 is up with its token, and the app's watch armed with the card on the phone: it holds at once. */
  async function held() {
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    assert.equal((await report({ holds: true })).status, 204);
    assert.equal(await stateOf(), 'holding');
  }

  test('held: the card is followed, and its question comes with no alert and no notification', async () => {
    await held();
    assert.equal((await cycle('6:44:00'))[0].event, 'update', 'The minutes go on');
    const [boarding] = await cycle('7:11:30');
    assert.equal(boarding['content-state'].phase, 'boarding');
    const [asking] = await cycle('7:13:30');
    assert.equal(asking['content-state'].asks, true);
    assert.equal(asking.alert, undefined, 'No buzz while the app decides');
    assert.equal(apns.pushes.length, 0, 'No notification');
    assert.deepEqual(await cycle('7:19:30'), [], 'Nothing more before the hold ends');
    assert.equal(await stateOf(), 'holding');
  });

  test('a token report during the hold (a relaunch in the background) keeps it held and silent', async () => {
    await held();
    assert.equal((await report({ token: ACTIVITY_TOKEN })).status, 204);
    assert.equal((await report({})).status, 204, 'The app’s own card start');
    assert.equal(await stateOf(), 'holding');
    const [asking] = await cycle('7:13:30');
    assert.equal(asking['content-state'].asks, true);
    assert.equal(asking.alert, undefined);
    assert.equal(apns.pushes.length, 0);
  });

  test('holds: false with no held row makes no row and changes nothing', async () => {
    await setUp();
    assert.equal((await report({ holds: false })).status, 204);
    assert.equal(await rows(), 0, 'A row with no token would keep the server from starting the card');
    assert.equal((await cycle('6:43:00'))[0].event, 'start');
    await report({ token: ACTIVITY_TOKEN });
    await report({ holds: false });
    assert.equal(await stateOf(), 'started');
    await report({ asked: true });
    await report({ holds: false });
    assert.equal(await stateOf(), 'asked', 'Only a held row is let go');
    await report({ holds: true });
    assert.equal(await stateOf(), 'asked', 'A hold never takes a silent question back');
  });

  test('let go: the question goes again at the next cycle, with its alert', async () => {
    await held();
    const [silent] = await cycle('7:13:30');
    assert.equal(silent.alert, undefined);
    assert.equal((await report({ holds: false })).status, 204, 'Can’t tell, with the app in the background');
    assert.deepEqual(await activity(), { token: ACTIVITY_TOKEN, state: 'started', shown: RELEASED }, 'The question’s mark comes off; `shown` stays');
    const [asking] = await cycle('7:14:30');
    assert.equal(asking['content-state'].asks, true);
    assert.deepEqual(asking.alert, ASK_ALERT, 'One buzz');
    assert.equal(apns.pushes.length, 0, 'With a card, no notification');
    assert.deepEqual(await cycle('7:15:30'), [], 'Asked once');
    assert.equal((await activity())!.shown, ASKED);
  });

  test('a hold that comes after the question buzzed takes nothing back: no second buzz at the release or the hold’s end', async () => {
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    const [asking] = await cycle('7:13:30');
    assert.deepEqual(asking.alert, ASK_ALERT, 'Asked with its buzz before the app armed (it arms up to 2 min after L)');
    assert.equal((await report({ holds: true })).status, 204);
    assert.equal(await stateOf(), 'started', 'The card stays as it was');
    await report({ holds: false });
    assert.deepEqual(await activity(), { token: ACTIVITY_TOKEN, state: 'started', shown: ASKED }, 'Nothing to let go');
    assert.deepEqual(await cycle('7:14:30'), [], 'No second buzz after the release');
    await report({ holds: true });
    assert.deepEqual(await cycle('7:20:00'), [], 'None at the hold’s end either');
    assert.equal(apns.pushes.length, 0);
  });

  test('let go, then the alert removed before the next cycle: the sweep still sees the card and ends it', async () => {
    await held();
    await cycle('7:13:30');
    await report({ holds: false });
    await deleteRule();
    const [end] = await cycle('7:14:30');
    assert.equal(end.event, 'end');
    assert.equal(end['content-state'].title, '7:13 AM departed', 'The line it last showed');
    assert.equal(await rows(), 0);
    assert.equal(apns.pushes.length, 0);
  });

  test('the app never lets go: the hold ends by itself 7 min after the train left, and the question buzzes once', async () => {
    await held();
    assert.equal((await cycle('7:13:30'))[0].alert, undefined);
    assert.deepEqual(await cycle('7:19:59'), []);
    const [asking] = await cycle('7:20:00');
    assert.equal(asking['content-state'].asks, true);
    assert.deepEqual(asking.alert, ASK_ALERT);
    assert.equal(await stateOf(), 'started');
    assert.deepEqual(await cycle('7:21:00'), [], 'Once');
    assert.equal((await cycle('7:23:00'))[0].event, 'end', 'The question still ends at its time');
    assert.equal(apns.pushes.length, 0, 'With a card, no notification');
  });

  test('a late train: the hold ends 7 min after its expected departure', async () => {
    await held();
    const [silent] = await cycle('7:17:30', delayFeed('7:17', 4));
    assert.equal(silent['content-state'].asks, true);
    assert.equal(silent.alert, undefined);
    assert.deepEqual(await cycle('7:23:59', delayFeed('7:23', 4)), []);
    const [asking] = await cycle('7:24:00', delayFeed('7:24', 4));
    assert.deepEqual(asking.alert, ASK_ALERT);
  });

  test('a 6 min ride: the hold ends 90 s before the question does', async () => {
    // The 7:07 from Bronte to Oakville, the same train: the question ends at the rider's stop at 7:13.
    const stations = { originId: 'BO', destinationId: 'OA' };
    assert.equal((await call(api, 'PUT', `/v1/installations/${INSTALLATION}`, { deviceToken: TOKEN, timeFormat: '12h', startToken: START_TOKEN })).status, 204);
    const bronte = { origin: { id: 'BO', name: 'Bronte GO' }, destination: { id: 'OA', name: 'Oakville GO' }, scheduledDeparture: new Date(at('7:07')).toISOString() };
    assert.equal((await saveRule(bronte)).status, 200);
    assert.equal((await cycle('6:37:00'))[0].event, 'start');
    await report({ ...stations, token: ACTIVITY_TOKEN });
    await report({ ...stations, holds: true });
    const [silent] = await cycle('7:07:30');
    assert.equal(silent['content-state'].asks, true);
    assert.equal(silent.alert, undefined);
    assert.equal(silent['stale-date'], at('7:13') / 1000);
    assert.deepEqual(await cycle('7:11:29'), []);
    const [asking] = await cycle('7:11:30');
    assert.deepEqual(asking.alert, { title: 'On the 7:07 AM train?', body: '', sound: 'default' }, 'Inside the ride’s window');
  });

  test('the app asks itself during the hold (in front, or not on board): silent to the end', async () => {
    await held();
    assert.equal((await report({ asked: true })).status, 204);
    assert.equal(await stateOf(), 'asked');
    const [asking] = await cycle('7:13:30');
    assert.equal(asking['content-state'].asks, true);
    assert.equal(asking.alert, undefined);
    assert.deepEqual(await cycle('7:20:00'), [], 'No hold left to end');
    assert.equal((await cycle('7:23:00'))[0].event, 'end');
    assert.equal(apns.pushes.length, 0);
    assert.ok(apns.activityPushes.slice(1).every((push) => !(push.payload as { aps: { alert?: unknown } }).aps.alert), 'No buzz after the start');
  });

  test('the ride starts during the hold: nothing more is sent', async () => {
    await held();
    assert.equal((await cycle('7:13:30'))[0].alert, undefined);
    assert.equal((await report({ handedOff: true })).status, 204);
    assert.equal(await stateOf(), 'handedOff');
    await report({ holds: false });
    assert.equal(await stateOf(), 'handedOff', 'A late let-go changes nothing');
    assert.deepEqual(await cycle('7:15:00'), []);
    assert.deepEqual(await cycle('7:20:00'), [], 'No hold to end');
    assert.deepEqual(await cycle('7:23:00'), [], 'No end: it is the ride’s card');
    assert.equal(apns.pushes.length, 0);
  });

  test('a hold with no card to reach: no notification until the app lets go', async () => {
    await setUp(INSTALLATION, null);
    assert.equal((await report({ holds: true })).status, 204, 'From L − 120 s, with no card');
    assert.deepEqual(await activity(), { token: null, state: 'holding', shown: null });
    await cycle('7:13:30');
    await cycle('7:15:30');
    assert.equal(questions(), 0);
    await report({ holds: false });
    await cycle('7:16:30');
    assert.equal(questions(), 1, 'The question as a notification');
    await cycle('7:17:30');
    assert.equal(questions(), 1, 'Once');
  });

  test('a hold with no card to reach, and the app never lets go: the notification at the hold’s end', async () => {
    await setUp(INSTALLATION, null);
    await report({ holds: true });
    await cycle('7:13:30');
    await cycle('7:19:59');
    assert.equal(questions(), 0);
    await cycle('7:20:00');
    assert.equal(questions(), 1);
    assert.equal(apns.pushes[0].title, 'On the 7:13 AM train?');
    assert.equal(await stateOf(), 'notified');
    await cycle('7:21:00');
    assert.equal(questions(), 1, 'Once');
  });

  test('the alert removed during the hold, then Undo: a fresh card starts', async () => {
    await held();
    assert.equal((await report({ removed: true })).status, 204);
    assert.deepEqual({ ...(await activity()), shown: undefined }, { token: null, state: 'removed', shown: undefined });
    assert.deepEqual(await cycle('6:45:00'), [], 'Nothing follows the ended card');
    await deleteRule();
    assert.equal((await saveRule()).status, 200, 'Undo');
    assert.equal(await rows(), 0, 'The removed card is forgotten');
    const [start] = await cycle('6:46:00');
    assert.equal(start.event, 'start');
    assert.equal(apns.activityPushes.at(-1)!.token, START_TOKEN);
  });

  test('the alert gone during the hold: the sweep ends the held card', async () => {
    await held();
    await deleteRule();
    const [end] = await cycle('6:45:00');
    assert.equal(end.event, 'end');
    assert.equal(await rows(), 0);

    // A held card the app started that no cycle followed yet: the rule's DELETE releases it to the sweep too.
    db = memoryD1();
    apns = new FakeApns();
    await saveSampleTimetables(db, ['20261109']);
    await setUp();
    await report({});
    await report({ token: ACTIVITY_TOKEN });
    await report({ holds: true });
    await deleteRule();
    assert.equal((await cycle('6:45:00'))[0].event, 'end');
    assert.equal(await rows(), 0);
  });
});

describe('the rules', () => {
  const train: Departure = { scheduled: at('7:13'), scheduledArrival: at('7:47'), status: null, origin: 'Oakville GO', destination: 'Union Station GO' };

  test('the window: 30 min before, Boarding now for the last 2, the question for 10 after or to your stop', () => {
    assert.equal(phaseAt(train, at('6:42:59')), 'before');
    assert.equal(phaseAt(train, at('6:43')), 'countingDown');
    assert.equal(phaseAt(train, at('7:10:59')), 'countingDown');
    assert.equal(phaseAt(train, at('7:11')), 'boarding');
    assert.equal(phaseAt(train, at('7:13')), 'asking', 'At the departure, not before');
    assert.equal(phaseAt(train, at('7:22:59')), 'asking');
    assert.equal(phaseAt(train, at('7:23')), 'over');
    const short = { ...train, scheduledArrival: at('7:19') };
    assert.equal(phaseAt(short, at('7:18:59')), 'asking');
    assert.equal(phaseAt(short, at('7:19')), 'over', 'At your stop if sooner');
    const late = { ...train, status: { kind: 'running' as const, delayMin: 4, expected: at('7:17'), reportedAt: at('7:00') } };
    assert.equal(phaseAt(late, at('6:46:30')), 'before', 'From the expected departure');
    assert.equal(phaseAt(late, at('6:47')), 'countingDown');
    assert.equal(phaseAt(late, at('7:16:59')), 'boarding', 'A delayed train asks at its expected time');
    assert.equal(phaseAt(late, at('7:17')), 'asking');
    assert.equal(phaseAt(late, at('7:27')), 'over');
    assert.equal(phaseAt({ ...train, status: { kind: 'skipped', stop: 'destination', reportedAt: at('7:00') } }, at('7:00')), 'over');
  });

  test('the line names the station as the app does (TT-272, D140): said short, the same while boarding, gone once it left', () => {
    assert.equal(cardName('Union Station GO'), 'Union', 'StationNames.short');
    assert.equal(cardName('Allandale Waterfront GO'), 'Allandale Waterfront');
    assert.equal(cardName('Station'), 'Station', 'Never empty');
    const union = { ...train, origin: 'Union Station GO' };
    const counting = contentState(union, 'countingDown', at('7:00'), '24h');
    assert.equal(counting.title, '07:13 from Union');
    assert.equal(counting.station, 'Union');
    assert.equal(counting.label, 'Platform');
    const boarding = contentState(union, 'boarding', at('7:12'), '24h');
    assert.equal(boarding.title, '07:13 from Union');
    assert.equal(boarding.label, 'Boarding', 'Over the filled pill');
    const asking = contentState(union, 'asking', at('7:14'), '24h');
    assert.equal(asking.title, '07:13 departed');
    assert.equal(asking.station, undefined);
    assert.equal(asking.label, '');
  });

  test('on time with live data, a small lateness, the minutes, and the update time does not count as a change', () => {
    const onTime = { ...train, status: { kind: 'running' as const, delayMin: 1, expected: at('7:14'), reportedAt: at('7:00') } };
    const state = contentState(onTime, 'countingDown', at('7:00'), '12h');
    assert.equal(state.title, '7:14 AM from Oakville', 'The expected time, not late under 3 min');
    assert.equal(state.delay, undefined);
    assert.equal(state.late, false);
    assert.equal(state.countdownEnd, at('7:14') / 1000);
    assert.equal(state.minutes, '14 min');
    assert.equal(signature(state), signature({ ...state, updated: 'Updated 7:01 AM' }));
    assert.notEqual(signature(state), signature(contentState(onTime, 'countingDown', at('7:01'), '12h')), 'A new minute');
    // The expected time moving by a few seconds sends nothing; by a minute it does.
    const seconds = (ms: number) => ({ ...onTime, status: { ...onTime.status, expected: at('7:14') + ms } });
    assert.equal(signature(state), signature(contentState(seconds(8_000), 'countingDown', at('7:00'), '12h')));
    assert.notEqual(signature(state), signature(contentState(seconds(60_000), 'countingDown', at('7:00'), '12h')));
  });

  test('APNs gets the live activity push type, its topic and priority 10', async () => {
    const requests: { url: string; init: RequestInit }[] = [];
    const keys = (await crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign'])) as CryptoKeyPair;
    const pkcs8 = new Uint8Array((await crypto.subtle.exportKey('pkcs8', keys.privateKey)) as ArrayBuffer);
    const key = `-----BEGIN PRIVATE KEY-----\n${btoa(String.fromCharCode(...pkcs8))}\n-----END PRIVATE KEY-----\n`;
    const client = new ApnsClient({ key, keyId: 'ABC123DEFG', teamId: 'TEAM123456', topic: 'ca.traintimes.TrainTimes' }, async (url, init) => {
      requests.push({ url: String(url), init: init! });
      return new Response(null, { status: 200 });
    });
    const result = await client.sendLiveActivity({ token: START_TOKEN, environment: 'production', payload: { aps: { event: 'start' } }, expiration: at('7:15') }, at('6:43'));
    assert.equal(result, 'sent');
    assert.equal(requests[0].url, `https://api.push.apple.com/3/device/${START_TOKEN}`);
    const headers = requests[0].init.headers as Record<string, string>;
    assert.equal(headers['apns-push-type'], 'liveactivity');
    assert.equal(headers['apns-topic'], 'ca.traintimes.TrainTimes.push-type.liveactivity');
    assert.equal(headers['apns-priority'], '10');
    assert.equal(headers['apns-expiration'], String(at('7:15') / 1000));
    assert.equal(requests[0].init.body, JSON.stringify({ aps: { event: 'start' } }));
  });
});

describe('the Lock Screen card switched off (TT-264)', () => {
  const ASK_ALERT = { title: 'On the 7:13 AM train?', body: '', sound: 'default' };
  const questions = () => apns.pushes.filter((push) => push.category === 'depart.question').length;
  const activity = () => db.prepare('SELECT token, state FROM activities').first<{ token: string | null; state: string }>();
  /** The rider's switch, sent with the registration as the app does. */
  const switchCard = (on: boolean | undefined, installation = INSTALLATION) =>
    call(api, 'PUT', `/v1/installations/${installation}`, { deviceToken: TOKEN, timeFormat: '12h', startToken: START_TOKEN, liveActivities: on });

  test('off before the window: no card starts, nothing follows, and the question goes once as the notification', async () => {
    await setUp();
    assert.equal((await switchCard(false)).status, 204);
    assert.deepEqual(await cycle('6:43:00'), [], 'No push-to-start at T−30');
    assert.deepEqual(await cycle('7:11:30'), [], 'No Boarding now');
    assert.equal(await activity(), null, 'No card row: the push-to-start token is kept but not used');
    assert.equal(apns.pushes.length, 0, 'No notification before it leaves');
    assert.deepEqual(await cycle('7:13:30'), [], 'No question on a card');
    assert.equal(questions(), 1, 'The question as its notification');
    assert.equal(apns.pushes[0].title, 'On the 7:13 AM train?');
    assert.deepEqual(await cycle('7:14:30'), []);
    assert.deepEqual(await cycle('7:23:30'), [], 'No end: there is no card');
    assert.equal(questions(), 1, 'Once');
    assert.deepEqual(await db.prepare('SELECT token FROM start_tokens').first(), { token: START_TOKEN });
  });

  test('off while the card runs: the app ended it, and nothing pushes to it again, the sweep included', async () => {
    await setUp();
    assert.equal((await cycle('6:43:00'))[0].event, 'start');
    await report({ token: ACTIVITY_TOKEN });
    assert.equal((await cycle('6:44:00'))[0].event, 'update');
    assert.equal((await switchCard(false)).status, 204);
    assert.deepEqual(await activity(), { token: null, state: 'started' }, 'The card’s token is gone');
    assert.deepEqual(await cycle('6:45:00'), [], 'No update');
    assert.deepEqual(await cycle('7:13:30'), [], 'No question on the card');
    assert.equal(questions(), 1, 'It goes as the notification');
    assert.deepEqual(await cycle('7:23:30'), [], 'No end');

    // The alert removed while it is off: the sweep finds nothing to end.
    db = memoryD1();
    apns = new FakeApns();
    await saveSampleTimetables(db, ['20261109']);
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    await cycle('6:44:00');
    await switchCard(false);
    await deleteRule();
    assert.deepEqual(await cycle('6:45:00'), [], 'The sweep pushes nothing to a phone that turned the card off');
    assert.deepEqual(await cycle('6:46:00'), []);
  });

  test('off after the card asked with its alert: the question never goes again as the notification', async () => {
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    const [asking] = await cycle('7:13:30');
    assert.deepEqual(asking.alert, ASK_ALERT, 'The question on the card, with its buzz');
    assert.equal((await switchCard(false)).status, 204);
    assert.deepEqual(await activity(), { token: null, state: 'notified' }, 'Marked as asked');
    assert.deepEqual(await cycle('7:14:30'), [], 'Nothing to the ended card');
    assert.deepEqual(await cycle('7:16:30'), []);
    assert.equal(questions(), 0, 'No second question as a notification');
  });

  test('a token that comes after the switch (a start already on its way) is never pushed to', async () => {
    await setUp();
    await switchCard(false);
    assert.equal((await report({ token: ACTIVITY_TOKEN })).status, 204);
    assert.deepEqual(await cycle('6:44:00'), [], 'No update');
    assert.deepEqual(await cycle('7:13:30'), [], 'No question on it');
    assert.equal(questions(), 1, 'The notification instead');
    assert.deepEqual(await cycle('7:23:30'), [], 'No end');
  });

  test('a silent or held question stays silent with the card off, and a hold let go asks with the notification', async () => {
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    await report({ asked: true });
    await switchCard(false);
    assert.deepEqual(await cycle('7:13:30'), []);
    assert.equal(apns.pushes.length, 0, 'The app in front asks itself');

    db = memoryD1();
    apns = new FakeApns();
    await saveSampleTimetables(db, ['20261109']);
    await setUp();
    await cycle('6:43:00');
    await report({ token: ACTIVITY_TOKEN });
    await report({ holds: true });
    await switchCard(false);
    assert.deepEqual(await cycle('7:13:30'), [], 'No question on the card');
    assert.equal(questions(), 0, 'Held: silent while the app decides');
    await report({ holds: false });
    await cycle('7:14:30');
    assert.equal(questions(), 1, 'Let go: the notification');
  });

  test('on again: cards start as before, so a train whose window is open and that had no card gets one', async () => {
    await setUp();
    await switchCard(false);
    assert.deepEqual(await cycle('6:43:00'), []);
    assert.equal((await switchCard(true)).status, 204);
    const [start] = await cycle('6:44:00');
    assert.equal(start.event, 'start', 'This one’s window is still open with no card in it');
    assert.equal(apns.activityPushes.at(-1)!.token, START_TOKEN);
    await report({ token: ACTIVITY_TOKEN });
    const [asking] = await cycle('7:13:30');
    assert.equal(asking['content-state'].asks, true);
    assert.deepEqual(asking.alert, ASK_ALERT, 'The question on the card again, with its buzz');
    assert.equal(questions(), 0);
  });

  test('a registration with no switch (an older build, or the token refreshed) leaves it as it is', async () => {
    await setUp();
    await switchCard(false);
    assert.equal((await switchCard(undefined)).status, 204);
    assert.deepEqual(await cycle('6:43:00'), [], 'Still off');
    assert.deepEqual(await db.prepare('SELECT * FROM cards_off').first(), { installation_id: INSTALLATION });
    assert.deepEqual(await switchCard('no' as unknown as boolean), { status: 400, json: { error: 'invalid', field: 'liveActivities' } });
  });

  test('another rider on the same train keeps their card', async () => {
    await setUp();
    await setUp(OTHER);
    await switchCard(false);
    const starts = await cycle('6:43:00');
    assert.equal(starts.length, 1);
    assert.equal(starts[0].event, 'start');
  });
});

describe('the API', () => {
  test('stores the push-to-start token with the registration, and keeps it when left out', async () => {
    const base = `/v1/installations/${INSTALLATION}`;
    assert.equal((await call(api, 'PUT', base, { deviceToken: TOKEN, timeFormat: '12h', startToken: START_TOKEN.toUpperCase() })).status, 204);
    assert.equal((await call(api, 'PUT', base, { deviceToken: TOKEN, timeFormat: '24h' })).status, 204);
    assert.deepEqual(await db.prepare('SELECT * FROM start_tokens').first(), { installation_id: INSTALLATION, token: START_TOKEN });
    assert.deepEqual(await call(api, 'PUT', base, { deviceToken: TOKEN, timeFormat: '12h', startToken: 'xyz' }), { status: 400, json: { error: 'invalid', field: 'startToken' } });
  });

  test('an activity report needs a registered installation and good fields', async () => {
    assert.deepEqual(await report({ token: ACTIVITY_TOKEN }), { status: 404, json: { error: 'unknownInstallation' } });
    await setUp();
    assert.deepEqual(await report({ token: 'no' }), { status: 400, json: { error: 'invalid', field: 'token' } });
    assert.deepEqual(await report({ serviceDate: 'today' }), { status: 400, json: { error: 'invalid', field: 'serviceDate' } });
    assert.deepEqual(await report({ handedOff: 'yes' }), { status: 400, json: { error: 'invalid', field: 'handedOff' } });
    assert.deepEqual(await report({ asked: 'yes' }), { status: 400, json: { error: 'invalid', field: 'asked' } });
    assert.deepEqual(await report({ holds: 'yes' }), { status: 400, json: { error: 'invalid', field: 'holds' } });
    assert.deepEqual(await report({ holds: null }), { status: 400, json: { error: 'invalid', field: 'holds' } });
    assert.equal((await call(api, 'GET', `/v1/installations/${INSTALLATION}/activities`)).status, 405);
  });

  test('deleting the installation deletes its tokens and activities', async () => {
    await setUp();
    await report({ token: ACTIVITY_TOKEN });
    assert.equal((await call(api, 'DELETE', `/v1/installations/${INSTALLATION}`)).status, 204);
    assert.equal(await db.prepare('SELECT * FROM start_tokens').first(), null);
    assert.equal(await db.prepare('SELECT * FROM activities').first(), null);
  });

  test('deleting the installation deletes its Lock Screen card switch (TT-264)', async () => {
    await setUp();
    await call(api, 'PUT', `/v1/installations/${INSTALLATION}`, { deviceToken: TOKEN, timeFormat: '12h', liveActivities: false });
    assert.notEqual(await db.prepare('SELECT * FROM cards_off').first(), null);
    assert.equal((await call(api, 'DELETE', `/v1/installations/${INSTALLATION}`)).status, 204);
    assert.equal(await db.prepare('SELECT * FROM cards_off').first(), null);
  });
});
