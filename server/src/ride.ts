// A shared train (TT-290, D158): traintimes.ca/ride/?t=<trip id>&d=<yyyymmdd>&f=<stop>&to=<stop> is one static page that
// asks
//
//   GET /v1/ride?trip=&date=&from=&to=
//
// for one train between two stations: its line, the two stations, the scheduled and expected departure and arrival,
// minutes late, the stops from one station to the other with their times, how many of them the train has left and a
// `state`. It is made from the timetable in D1 (the one trip, read with `json_extract`, so the day's JSON is never parsed
// here) and the TripUpdates copy the relay already holds, so it adds no call to GO. Each answer, a 404 too, is kept 30 s
// in the data centre's cache: any number of viewers of a link cost one computation per 30 s, well inside the Workers
// Free plan (D43). A link holds timetable facts only (the train, its day and two stations) and nothing is stored per
// share. Only traintimes.ca gets CORS headers, so no other site can read it from a visitor's browser.

import { LINE_COLORS } from './activity.ts';
import { WEB_ORIGINS } from './feedback.ts';
import { decodeFeed, tripUpdatesOn, type StopTimeEvent, type StopTimeUpdate, type TripUpdate } from './realtime.ts';
import type { Snapshot } from './relay.ts';
import { STATION_NAMES } from './stations.ts';
import { addDays, gtfsInstant, serviceDate } from './time.ts';
import type { TimetableTrip } from './timetable.ts';

/** An answer is computed at most once per this long per link and data centre. */
export const RIDE_SECONDS = 30;
const FRESH_MS = RIDE_SECONDS * 1000;
/** GO drops a stop from a trip's update once the train has left it (D89); believed from this long before its time. */
const LEAD_MS = 60_000;

/** GO's line names by line id (`GOLineColor.lines` in the app). */
export const LINE_NAMES: Readonly<Record<string, string>> = {
  LW: 'Lakeshore West',
  MI: 'Milton',
  KI: 'Kitchener',
  BR: 'Barrie',
  RH: 'Richmond Hill',
  ST: 'Stouffville',
  LE: 'Lakeshore East',
};

export type RideState = 'scheduled' | 'on_the_way' | 'arrived' | 'cancelled';

/** One call of the train between the two stations. Times are epoch ms: the origin's departure, every other stop's arrival. */
export interface RideStop {
  name: string;
  scheduled: number;
  expected: number;
  /** The feed says the train will not stop here. */
  skipped?: true;
}

export interface RideAnswer {
  state: RideState;
  line: { id: string; name: string; color: string | null };
  /** The two stations' names, "Clarkson" and "Union". */
  from: string;
  to: string;
  departure: { scheduled: number; expected: number };
  arrival: { scheduled: number; expected: number };
  /** Whole minutes late at the destination, 0 when on time or early. */
  minutesLate: number;
  /** From the origin to the destination, both included. */
  stops: RideStop[];
  /** How many of `stops` the train has left, from the origin on (all of them once arrived). */
  passed: number;
  /** The live feed has this train. */
  live: boolean;
  /** When GO wrote the live feed that was read, epoch ms; null when the feed could not be read (the timetable alone). */
  updated: number | null;
}

/** Seconds late against a scheduled instant: from the estimated time, else the reported delay. */
function eventLateness(event: StopTimeEvent | undefined, scheduled: number): number | null {
  if (!event) return null;
  if (event.time !== undefined) return (event.time - scheduled) / 1000;
  return event.delay ?? null;
}

/** Seconds late at a stop: its departure's time or delay, else its arrival's (GO posts departures, D89). */
function lateness(update: StopTimeUpdate, arrival: number, departure: number): number | null {
  return eventLateness(update.departure, departure) ?? eventLateness(update.arrival, arrival);
}

/**
 * The page's answer for a trip between the stops at positions `from` and `to`, with the trip's update in the live feed
 * (`update`, left out when the feed does not have it) and the feed's time (null when it could not be read).
 *
 * Each stop's expected time carries the latest estimate before it down the line, as GTFS-realtime defines (the ride
 * screen reads lateness the same way); NO_DATA ends the carried delay, and a trip-wide delay counts until a stop says
 * more. The train never leaves its origin early (D89). It has left a stop once that stop's expected time has come, or
 * from a minute before it once the feed no longer lists the stop (D89), the rule `BoardingRule` and `hasLeftOrigin` use.
 */
export function rideAnswer(
  trip: TimetableTrip,
  date: string,
  from: number,
  to: number,
  update: TripUpdate | undefined,
  updated: number | null,
  now: number,
): RideAnswer {
  const cancelled = update?.cancelled === true;
  const byStop = new Map<string, StopTimeUpdate>();
  if (update && !cancelled) for (const stop of update.stopTimeUpdates) if (stop.stopId !== undefined) byStop.set(stop.stopId, stop);

  const scheduled: number[] = [];
  const expected: number[] = [];
  const skipped: boolean[] = [];
  let carried: number | null = cancelled ? null : (update?.delay ?? null);
  for (let i = 0; i <= to; i++) {
    const arrival = gtfsInstant(date, trip.arrivals[i]);
    const departure = gtfsInstant(date, trip.departures[i]);
    const stop = byStop.get(trip.stops[i]);
    if (stop?.relationship === 'scheduled') carried = lateness(stop, arrival, departure) ?? carried;
    else if (stop?.relationship === 'noData') carried = null;
    skipped[i] = stop?.relationship === 'skipped';
    scheduled[i] = i === from ? departure : arrival;
    expected[i] = scheduled[i] + (carried ?? 0) * 1000;
    if (i === from) expected[i] = Math.max(expected[i], scheduled[i]);
  }

  const listed = [...byStop.keys()].map((id) => trip.stops.indexOf(id)).filter((position) => position >= 0);
  const firstListed = listed.length > 0 ? Math.min(...listed) : Infinity;
  const left = (i: number) => now >= expected[i] || (firstListed > i && listed.length > 0 && now >= expected[i] - LEAD_MS);

  const arrived = !cancelled && left(to);
  let passed = 0;
  if (arrived) passed = to - from + 1;
  else if (!cancelled) while (from + passed < to && left(from + passed)) passed++;
  const state: RideState = cancelled ? 'cancelled' : arrived ? 'arrived' : passed > 0 ? 'on_the_way' : 'scheduled';

  const stops: RideStop[] = [];
  for (let i = from; i <= to; i++) {
    const stop: RideStop = { name: STATION_NAMES[trip.stops[i]] ?? trip.stops[i], scheduled: scheduled[i], expected: expected[i] };
    if (skipped[i]) stop.skipped = true;
    stops.push(stop);
  }
  return {
    state,
    line: { id: trip.line, name: LINE_NAMES[trip.line] ?? trip.line, color: LINE_COLORS[trip.line] ?? null },
    from: stops[0].name,
    to: stops[stops.length - 1].name,
    departure: { scheduled: scheduled[from], expected: expected[from] },
    arrival: { scheduled: scheduled[to], expected: expected[to] },
    minutesLate: Math.max(0, Math.trunc((expected[to] - scheduled[to]) / 60_000)),
    stops,
    passed,
    live: update !== undefined,
    updated,
  };
}

export interface RideDependencies {
  db: D1Database;
  /** The relay's TripUpdates copy; null while GO fails. */
  tripUpdates: () => Promise<Snapshot | null>;
  /** The data centre's cache (`caches.default`); none in tests unless faked. */
  cache?: Pick<Cache, 'match' | 'put'> | null;
  now: number;
}

const TRIP = /^[A-Za-z0-9_.:-]{1,80}$/;
const DATE = /^\d{8}$/;
const STOP = /^[A-Za-z0-9]{1,8}$/;

/** The cache key's origin: the Cache API keys on URLs of the Worker's own zone. */
const CACHE_ORIGIN = 'https://alerts.traintimes.ca/__ride/';

function json(status: number, body: unknown, extra: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json', ...extra } });
}

/** `GET /v1/ride`, with CORS headers for traintimes.ca only. */
export async function handleRide(request: Request, deps: RideDependencies): Promise<Response> {
  const response = await answer(request, deps);
  const origin = request.headers.get('origin');
  if (!origin || !WEB_ORIGINS.includes(origin)) return response;
  const headers = new Headers(response.headers);
  headers.set('access-control-allow-origin', origin);
  headers.set('vary', 'origin');
  return new Response(response.body, { status: response.status, headers });
}

async function answer(request: Request, deps: RideDependencies): Promise<Response> {
  if (request.method !== 'GET') return json(405, { error: 'method' }, { allow: 'GET' });
  const query = new URL(request.url).searchParams;
  const trip = query.get('trip') ?? '';
  const date = query.get('date') ?? '';
  const from = query.get('from') ?? '';
  const to = query.get('to') ?? '';
  if (!TRIP.test(trip) || !DATE.test(date) || !STOP.test(from) || !STOP.test(to)) return json(400, { error: 'invalid' });

  const key = `${CACHE_ORIGIN}?${new URLSearchParams({ trip, date, from, to })}`;
  const cached = await deps.cache?.match(key).catch(() => undefined);
  if (cached && deps.now - Number(cached.headers.get('x-computed-at')) < FRESH_MS) {
    return new Response(cached.body, { status: cached.status, headers: browserHeaders() });
  }

  const { status, body } = await compute(deps, trip, date, from, to);
  const text = JSON.stringify(body);
  await deps.cache
    ?.put(key, new Response(text, { status, headers: { ...browserHeaders(), 'cache-control': `max-age=${RIDE_SECONDS}`, 'x-computed-at': String(deps.now) } }))
    .catch(() => {});
  return new Response(text, { status, headers: browserHeaders() });
}

function browserHeaders(): Record<string, string> {
  return { 'content-type': 'application/json', 'cache-control': `max-age=${RIDE_SECONDS / 2}` };
}

async function compute(
  deps: RideDependencies,
  tripId: string,
  date: string,
  fromId: string,
  toId: string,
): Promise<{ status: number; body: unknown }> {
  const notFound = { status: 404, body: { error: 'notFound' } };
  // The timetable keeps yesterday and the coming week (D43); an older link is a finished trip.
  const today = serviceDate(deps.now);
  if (date < addDays(today, -1) || date > addDays(today, 8)) return notFound;
  const row = await deps.db
    .prepare('SELECT json_extract(trips, ?) AS trip FROM timetables WHERE service_date = ?')
    .bind(`$."${tripId}"`, date)
    .first<{ trip: string | null }>();
  if (!row?.trip) return notFound;
  const trip = JSON.parse(row.trip) as TimetableTrip;
  const from = trip.stops.indexOf(fromId);
  const to = from < 0 ? -1 : trip.stops.indexOf(toId, from + 1);
  if (from < 0 || to < 0) return notFound;

  const snapshot = await deps.tripUpdates().catch(() => null);
  let update: TripUpdate | undefined;
  let updated: number | null = null;
  if (snapshot) {
    try {
      const feed = decodeFeed(snapshot.bytes, new Set([tripId]));
      update = tripUpdatesOn(feed, date).get(tripId);
      updated = feed.timestamp ?? snapshot.fetchedAt;
    } catch (error) {
      console.warn('TripUpdates decode failed', error);
    }
  }
  return { status: 200, body: rideAnswer(trip, date, from, to, update, updated, deps.now) };
}
