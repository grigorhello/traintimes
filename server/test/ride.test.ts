// A shared train's page (TT-290, D158): GET /v1/ride on the TT-130 sample timetable and the TT-131 sample feeds.

import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import type { TripUpdate } from '../src/realtime.ts';
import type { Snapshot } from '../src/relay.ts';
import { handleRide, rideAnswer, type RideAnswer } from '../src/ride.ts';
import type { TimetableTrip } from '../src/timetable.ts';
import { at, memoryD1, repoFile, saveSampleTimetables } from './support.ts';

let db: D1Database;

beforeEach(async () => {
  db = memoryD1();
  await saveSampleTimetables(db, ['20261109']);
});

const feed = (time: '0700' | '0701' | '0702'): Snapshot => ({
  bytes: repoFile(`Tests/UnitTests/Core/Realtime/tripupdates-${time}.pb`),
  fetchedAt: at(`7:0${time[3]}:05`),
});

function rig(snapshot: Snapshot | null, now = at('7:01')) {
  const store = new Map<string, Response>();
  const cache = {
    match: async (key: RequestInfo | URL) => store.get(String(key))?.clone(),
    put: async (key: RequestInfo | URL, response: Response) => void store.set(String(key), response),
  } as unknown as Pick<Cache, 'match' | 'put'>;
  const rig = {
    now,
    reads: 0,
    get: async (query: string, origin?: string) => {
      const headers = origin ? { origin } : undefined;
      const response = await handleRide(new Request(`https://alerts.traintimes.ca/v1/ride?${query}`, { headers }), {
        db,
        tripUpdates: async () => {
          rig.reads++;
          return snapshot;
        },
        cache,
        now: rig.now,
      });
      return { status: response.status, headers: response.headers, body: (await response.json()) as RideAnswer & { error?: string } };
    },
  };
  return rig;
}

const clock = (ms: number) =>
  new Date(ms).toLocaleTimeString('en-US', { timeZone: 'America/Toronto', hour: 'numeric', minute: '2-digit', second: '2-digit' });
const link = (trip: string, from = 'OA', to = 'UN', date = '20261109') => `trip=20261109-${trip}&date=${date}&from=${from}&to=${to}`;

test('on time: the line, the two stations, the stops between and the feed’s time', async () => {
  // LW-1258 at 7:02: the feed has Union a minute early and nothing at Oakville.
  const { status, body } = await rig(feed('0702'), at('7:02')).get(link('LW-1258'));
  assert.equal(status, 200);
  assert.equal(body.state, 'scheduled');
  assert.deepEqual(body.line, { id: 'LW', name: 'Lakeshore West', color: '#8B1A31' });
  assert.equal(body.from, 'Oakville');
  assert.equal(body.to, 'Union');
  assert.deepEqual(body.stops.map((s) => s.name), ['Oakville', 'Clarkson', 'Union']);
  assert.equal(clock(body.departure.scheduled), '8:13:00 AM');
  assert.equal(clock(body.departure.expected), '8:13:00 AM');
  assert.equal(clock(body.arrival.scheduled), '8:47:00 AM');
  assert.equal(clock(body.arrival.expected), '8:46:00 AM', 'Union’s own estimate');
  assert.equal(body.minutesLate, 0, 'early is on time');
  assert.equal(body.passed, 0);
  assert.equal(body.live, true);
  assert.equal(body.updated, at('7:02'), 'when GO wrote the feed');
});

test('late: the delay carries on down the line to every stop after it', async () => {
  // LW-1108 at 7:01: 9 min late at Oakville, no word after it.
  const { body } = await rig(feed('0701')).get(link('LW-1108'));
  assert.equal(body.state, 'scheduled');
  assert.equal(body.minutesLate, 9);
  assert.equal(clock(body.departure.expected), '7:30:00 AM');
  assert.deepEqual(
    body.stops.map((s) => `${s.name} ${clock(s.scheduled)} ${clock(s.expected)}`),
    [
      'Oakville 7:21:00 AM 7:30:00 AM',
      'Clarkson 7:28:00 AM 7:37:00 AM',
      'Port Credit 7:34:00 AM 7:43:00 AM',
      'Long Branch 7:41:00 AM 7:50:00 AM',
      'Mimico 7:48:00 AM 7:57:00 AM',
      'Exhibition 7:55:00 AM 8:04:00 AM',
      'Union 8:04:00 AM 8:13:00 AM',
    ],
  );
});

test('on the way: the stops left by their expected times', async () => {
  const { body } = await rig(feed('0701'), at('7:40')).get(link('LW-1108'));
  assert.equal(body.state, 'on_the_way');
  assert.equal(body.passed, 2, 'Oakville at 7:30 and Clarkson at 7:37, not Port Credit at 7:43');
});

test('arrived: the destination’s expected time has come, and every stop is passed', async () => {
  const { body } = await rig(feed('0701'), at('7:38')).get(link('LW-1108', 'OA', 'CL'));
  assert.equal(body.state, 'arrived');
  assert.equal(body.passed, 2);
  assert.equal(body.minutesLate, 9);
});

test('cancelled: the timetable’s times, nothing passed', async () => {
  const { body } = await rig(feed('0701'), at('7:40')).get(link('LW-1858'));
  assert.equal(body.state, 'cancelled');
  assert.equal(body.passed, 0);
  assert.equal(body.minutesLate, 0);
  assert.equal(body.arrival.expected, body.arrival.scheduled);
});

test('with the feed down the timetable answers alone, and says so', async () => {
  const { status, body } = await rig(null).get(link('LW-1108'));
  assert.equal(status, 200);
  assert.equal(body.live, false);
  assert.equal(body.updated, null);
  assert.equal(body.arrival.expected, body.arrival.scheduled);
});

test('an unknown trip, an old link and stations the train does not join answer 404', async () => {
  const r = rig(feed('0701'));
  assert.equal((await r.get(link('LW-9999'))).status, 404);
  assert.equal((await r.get(link('LW-1108', 'OA', 'UN', '20261107'))).status, 404, 'older than yesterday');
  assert.equal((await r.get(link('LW-1108', 'OA', 'KI'))).status, 404, 'not on the trip');
  assert.equal((await r.get(link('LW-1108', 'UN', 'OA'))).status, 404, 'the wrong way');
  assert.deepEqual((await r.get(link('LW-9999'))).body, { error: 'notFound' });
});

test('a malformed link answers 400, and only GET is taken', async () => {
  const r = rig(feed('0701'));
  assert.equal((await r.get('trip=20261109-LW-1108&date=2026-11-09&from=OA&to=UN')).status, 400);
  assert.equal((await r.get(`trip=${encodeURIComponent('x"]')}&date=20261109&from=OA&to=UN`)).status, 400);
  assert.equal((await r.get('trip=20261109-LW-1108&date=20261109&from=OA')).status, 400);
  const post = await handleRide(new Request(`https://alerts.traintimes.ca/v1/ride?${link('LW-1108')}`, { method: 'POST' }), {
    db,
    tripUpdates: async () => null,
    now: at('7:01'),
  });
  assert.equal(post.status, 405);
});

test('an answer, a 404 too, is computed once per 30 s per link', async () => {
  const r = rig(feed('0701'));
  const first = await r.get(link('LW-1108'));
  assert.equal(first.headers.get('cache-control'), 'max-age=15');
  r.now += 29_000;
  const again = await r.get(link('LW-1108'));
  assert.deepEqual(again.body, first.body);
  assert.equal(r.reads, 1, 'the second viewer cost nothing');
  await r.get(link('LW-1108', 'OA', 'CL'));
  assert.equal(r.reads, 2, 'another link is another answer');
  r.now += 1_000;
  await r.get(link('LW-1108'));
  assert.equal(r.reads, 3);

  const missing = rig(feed('0701'));
  assert.equal((await missing.get(link('LW-9999'))).status, 404);
  const counted = { count: 0 };
  const prepare = db.prepare.bind(db);
  db.prepare = (sql: string) => (counted.count++, prepare(sql));
  missing.now += 10_000;
  assert.equal((await missing.get(link('LW-9999'))).status, 404);
  assert.equal(counted.count, 0, 'the 404 came from the cache');
});

test('only traintimes.ca may read it from a browser', async () => {
  const r = rig(feed('0701'));
  for (const origin of ['https://traintimes.ca', 'https://www.traintimes.ca']) {
    const { headers } = await r.get(link('LW-1108'), origin);
    assert.equal(headers.get('access-control-allow-origin'), origin);
    assert.equal(headers.get('vary'), 'origin');
  }
  const other = await r.get(link('LW-1108'), 'https://example.com');
  assert.equal(other.headers.get('access-control-allow-origin'), null);
  assert.equal(other.status, 200, 'a server can still read it; a browser on another site cannot');
});

// The rule itself, with updates written by hand (GO lists only the stops still ahead, D89).

const lw1108: TimetableTrip = {
  line: 'LW',
  stops: ['AP', 'BO', 'OA', 'CL', 'PO', 'LO', 'MI', 'EX', 'UN'],
  arrivals: ['7:09', '7:15', '7:21', '7:28', '7:34', '7:41', '7:48', '7:55', '8:04'].map((t) => Number(t.split(':')[0]) * 3600 + Number(t.split(':')[1]) * 60),
  departures: [],
};
lw1108.departures = lw1108.arrivals;

const ahead = (...stops: [string, number][]): TripUpdate => ({
  tripId: '20261109-LW-1108',
  startDate: '20261109',
  cancelled: false,
  stopTimeUpdates: stops.map(([stopId, delay]) => ({ stopId, relationship: 'scheduled', departure: { delay } })),
});

test('a stop the feed has dropped is left from a minute before its time, never earlier', () => {
  const update = ahead(['PO', 0], ['UN', 0]);
  assert.equal(rideAnswer(lw1108, '20261109', 2, 8, update, at('7:27'), at('7:26:59')).passed, 1, 'Oakville only');
  assert.equal(rideAnswer(lw1108, '20261109', 2, 8, update, at('7:27'), at('7:27')).passed, 2, 'Clarkson at 7:28, dropped');
  // LW-1308 at 7:00 lists only NO_DATA at Oakville: Appleby and Bronte are still ahead at 7:39 and 7:45.
  const early = { ...ahead(), stopTimeUpdates: [{ stopId: 'OA', relationship: 'noData' as const }] };
  assert.equal(rideAnswer(lw1108, '20261109', 0, 8, early, at('7:00'), at('7:00')).state, 'scheduled');
});

test('the feed listing only stops past the destination is an arrival', () => {
  const answer = rideAnswer(lw1108, '20261109', 2, 3, ahead(['MI', 120], ['UN', 120]), at('7:30'), at('7:27:30'));
  assert.equal(answer.state, 'arrived');
  assert.equal(answer.passed, 2);
});

test('NO_DATA ends a carried delay; a skipped stop is marked; the origin is never left early', () => {
  const update: TripUpdate = {
    ...ahead(),
    stopTimeUpdates: [
      { stopId: 'OA', relationship: 'scheduled', departure: { delay: -120 } },
      { stopId: 'CL', relationship: 'scheduled', departure: { delay: 300 } },
      { stopId: 'PO', relationship: 'skipped' },
      { stopId: 'LO', relationship: 'noData' },
    ],
  };
  const answer = rideAnswer(lw1108, '20261109', 2, 8, update, at('7:00'), at('7:00'));
  assert.equal(answer.departure.expected, answer.departure.scheduled, 'GO never leaves early');
  assert.deepEqual(
    answer.stops.map((s) => (s.expected - s.scheduled) / 60_000),
    [0, 5, 5, 0, 0, 0, 0],
  );
  assert.deepEqual(answer.stops.map((s) => s.skipped === true), [false, false, true, false, false, false, false]);
  assert.equal(answer.minutesLate, 0);
});

test('a trip-wide delay counts until a stop says more', () => {
  const answer = rideAnswer(lw1108, '20261109', 2, 8, { ...ahead(['MI', 60]), delay: 180 }, at('7:00'), at('7:00'));
  assert.deepEqual(answer.stops.map((s) => (s.expected - s.scheduled) / 60_000), [3, 3, 3, 3, 1, 1, 1]);
  assert.equal(answer.minutesLate, 1);
});
