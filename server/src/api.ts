// The app's API: register the device token, then save, list and delete alert rules. Keyed by an anonymous
// installation id; no account (D5, rule 9).
//
//   PUT    /v1/installations/:installation                 { deviceToken, timeFormat, environment, startToken?,
//                                                           liveActivities?, platform? }
//   DELETE /v1/installations/:installation
//   PUT    /v1/installations/:installation/activities      { tripId, serviceDate, originId, destinationId, token?,
//                                                           handedOff?, asked?, removed?, holds?, restart? }
//   GET    /v1/installations/:installation/rules
//   PUT    /v1/installations/:installation/rules/:rule     { kind, tripId, serviceDate, line, scheduledDeparture,
//                                                           origin: { id, name }, destination: { id, name },
//                                                           weekdays?, paused? }
//   DELETE /v1/installations/:installation/rules/:rule
//
// `holds` on the activities PUT (TT-242, D120): the app's automatic-ride watch is deciding whether the rider left with the
// train, so the departure question's buzz waits. `true` holds it (the row becomes `holding`: the question comes with no
// alert and no notification goes); `false` lets it go (back to `started`, never a new row). A report with no `holds`,
// such as a token report, leaves a hold as it is. The minute cycle lets go by itself at `holdEnds` (`src/activity.ts`).
//
// `liveActivities` on the registration (TT-264, D136): the rider's Lock Screen card switch in Settings. `false` keeps the
// installation in `cards_off`, so the minute cycle sends it no push-to-start and follows none of its cards, and takes the
// token off the cards it follows now (the app ends them at the tap), so their question goes as the notification; `true`
// takes it out again, and cards start from the next alerted train's window. Left out (older builds), it stays as it is.
//
// `platform` on the registration (TT-300, D162): `ios` (left out: every iPhone build) or `android`. An Android phone's
// `deviceToken` is its FCM registration token, kept as it is (FCM tokens are case-sensitive, not hex), and the minute cycle
// sends to it through Firebase (`src/fcm.ts`). It sends `startToken` (the same FCM token) only once the app can show the
// departure card: until then no card starts and the question goes as its notification. A card's `token` on the activities
// PUT is that FCM token too; `environment` means nothing for it.
//
// `restart` on the activities PUT (TT-269): a ride the app followed ended this other train's card (one card at a time) and
// is over now. The row becomes `restart` with no token, and the minute cycle starts a fresh card while the train has not
// left, or marks it `ended` when it left during the ride (`followActivity` in `src/monitor.ts`). Never makes a row.

import { gtfsInstant, gtfsSeconds } from './time.ts';

export class BadRequest extends Error {}

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
}

const noContent = () => new Response(null, { status: 204 });

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const RULE_ID = /^[A-Za-z0-9._:-]{1,100}$/;
const TOKEN = /^[0-9a-f]{64,200}$/i;
/** Live Activity tokens, push-to-start and update (TT-178): hex, longer than a device token. */
const ACTIVITY_TOKEN = /^[0-9a-f]{32,400}$/i;
/** An Android phone's FCM registration token (TT-300): its device, push-to-start and card token alike. */
const FCM_TOKEN = /^[A-Za-z0-9_:.-]{32,4096}$/;
const FCM_TOKEN_MAX = 4096;

/** APNs tokens are hex and kept in lower case; an FCM token is case-sensitive and kept as it is. */
const stored = (token: string) => (/^[0-9a-f]+$/i.test(token) ? token.toLowerCase() : token);
const DATE = /^\d{8}$/;

function text(value: unknown, field: string, max = 100): string {
  if (typeof value !== 'string' || !value.trim() || value.length > max) throw new BadRequest(field);
  return value;
}

function oneOf<T extends string>(value: unknown, options: readonly T[], field: string): T {
  if (!options.includes(value as T)) throw new BadRequest(field);
  return value as T;
}

function station(value: unknown, field: string): { id: string; name: string } {
  const object = (value ?? {}) as Record<string, unknown>;
  return { id: text(object.id, `${field}.id`), name: text(object.name, `${field}.name`) };
}

async function body(request: Request): Promise<Record<string, unknown>> {
  const value = await request.json().catch(() => null);
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new BadRequest('body');
  return value as Record<string, unknown>;
}

interface RuleRow {
  id: string;
  kind: string;
  trip_id: string;
  service_date: string;
  line: string;
  departure: number;
  origin_id: string;
  origin_name: string;
  destination_id: string;
  destination_name: string;
  weekdays: string;
  paused: number;
  state: string;
  no_train_date: string | null;
}

/** A rule as the app reads it, with its server state: On, or Review needed; and "No matching train today". */
function ruleJSON(row: RuleRow) {
  return {
    id: row.id,
    kind: row.kind,
    tripId: row.trip_id,
    serviceDate: row.service_date,
    line: row.line,
    scheduledDeparture: new Date(gtfsInstant(row.service_date, row.departure)).toISOString(),
    origin: { id: row.origin_id, name: row.origin_name },
    destination: { id: row.destination_id, name: row.destination_name },
    weekdays: row.weekdays ? row.weekdays.split(',').map(Number) : [],
    paused: row.paused === 1,
    state: row.state === 'review' ? 'reviewNeeded' : 'on',
    noMatchingTrainOn: row.no_train_date,
  };
}

async function touch(db: D1Database, installation: string, now: number): Promise<boolean> {
  const result = await db.prepare('UPDATE installations SET last_seen = ? WHERE id = ?').bind(now, installation).run();
  return result.meta.changes > 0;
}

/**
 * A rule was removed or switched off (TT-240, D118): the installation's cards between its stations that no cycle has
 * followed yet get a `shown`, so the minute cycle's sweep ends them too if no other rule watches their train (a bell
 * turned on and off again within the minute). A card another rule still watches only gets its next update.
 */
function releaseActivities(db: D1Database, installation: string, originId: string, destinationId: string) {
  const stations = `|${originId}|${destinationId}`;
  return db
    .prepare(
      `UPDATE activities SET shown = '' WHERE installation_id = ? AND shown IS NULL
         AND state IN ('started', 'asked', 'holding') AND substr(key, -length(?)) = ?`,
    )
    .bind(installation, stations, stations)
    .run();
}

/**
 * A rule was saved switched on (TT-240, D118): the installation's cards of the trains it watches that the app ended
 * because their alert was gone are forgotten, so the train gets a fresh card at the next cycle (Undo, the bell again).
 * A This-trip rule forgets its own train's card only, so saving another alert on the route while a removed alert's DELETE
 * is still on its way does not start that train's card again; a Repeat rule's train is resolved by the cycle, so it
 * forgets the cards between its stations.
 */
function forgetRemovedActivities(db: D1Database, installation: string, rule: { kind: 'trip' | 'repeat'; serviceDate: string; tripId: string; originId: string; destinationId: string }) {
  const stations = `|${rule.originId}|${rule.destinationId}`;
  if (rule.kind === 'trip') {
    return db
      .prepare(`DELETE FROM activities WHERE installation_id = ? AND state = 'removed' AND key = ?`)
      .bind(installation, `${rule.serviceDate}|${rule.tripId}${stations}`)
      .run();
  }
  return db
    .prepare(`DELETE FROM activities WHERE installation_id = ? AND state = 'removed' AND substr(key, -length(?)) = ?`)
    .bind(installation, stations, stations)
    .run();
}

/**
 * The app's watch let go of its hold (TT-242, D120): a `holding` row goes back to `started`, and the question's mark comes
 * off what it showed (`withoutAsks` in `src/activity.ts`), so the next cycle sends the question again, with its alert, or
 * as the notification when the card has no token. `shown` is kept rather than cleared, so the sweep still sees the card.
 * Never makes a row: one with no token would keep the server from starting the train's card.
 */
function releaseHold(db: D1Database, installation: string, key: string) {
  return db
    .prepare(
      `UPDATE activities SET state = 'started',
         shown = CASE WHEN substr(shown, -5) = '|asks' THEN substr(shown, 1, length(shown) - 5) ELSE shown END,
         version = version + 1
       WHERE installation_id = ? AND key = ? AND state = 'holding'`,
    )
    .bind(installation, key)
    .run();
}

/**
 * The rider turned the Lock Screen card off (TT-264, D136): the installation goes in `cards_off`, and the cards a cycle
 * follows for it lose their token, so nothing pushes to them again, the sweep included, even once the card is turned on
 * again (the app ended them at the tap). A card that would have asked "On board?" asks with the notification instead, as
 * one with no token does today; a silent or held question stays silent, and a card that already asked with its alert is
 * marked `notified`, so the question never goes a second time.
 */
function turnCardsOff(db: D1Database, installation: string) {
  return db.batch([
    db.prepare('INSERT OR IGNORE INTO cards_off (installation_id) VALUES (?)').bind(installation),
    db
      .prepare(
        `UPDATE activities SET token = NULL,
           state = CASE WHEN state = 'started' AND substr(shown, -5) = '|asks' THEN 'notified' ELSE state END,
           version = version + 1
         WHERE installation_id = ? AND token IS NOT NULL AND state IN ('started', 'asked', 'holding')`,
      )
      .bind(installation),
  ]);
}

/** Deletes an installation and everything keyed to it. */
export function deleteInstallation(db: D1Database, installation: string) {
  return db.batch([
    db.prepare('DELETE FROM rules WHERE installation_id = ?').bind(installation),
    db.prepare('DELETE FROM watches WHERE installation_id = ?').bind(installation),
    db.prepare('DELETE FROM activities WHERE installation_id = ?').bind(installation),
    db.prepare('DELETE FROM start_tokens WHERE installation_id = ?').bind(installation),
    db.prepare('DELETE FROM cards_off WHERE installation_id = ?').bind(installation),
    db.prepare('DELETE FROM android_installations WHERE installation_id = ?').bind(installation),
    db.prepare('DELETE FROM installations WHERE id = ?').bind(installation),
  ]);
}

export async function handleRequest(request: Request, db: D1Database, now: number): Promise<Response> {
  const path = new URL(request.url).pathname.split('/').filter(Boolean);
  const isActivities = path.length === 4 && path[3] === 'activities';
  if (path[0] !== 'v1' || path[1] !== 'installations' || !path[2] || path.length > 5 || (path.length >= 4 && path[3] !== 'rules' && !isActivities)) {
    return json(404, { error: 'notFound' });
  }
  if (!UUID.test(path[2])) return json(400, { error: 'invalid', field: 'installation' });
  const installation = path[2].toLowerCase();
  const method = request.method;

  try {
    if (path.length === 3 && method === 'PUT') {
      const input = await body(request);
      // An iPhone unless it says it is an Android phone (TT-300); its tokens are FCM's then.
      const android = oneOf(input.platform ?? 'ios', ['ios', 'android'] as const, 'platform') === 'android';
      const token = text(input.deviceToken, 'deviceToken', android ? FCM_TOKEN_MAX : 200);
      if (!(android ? FCM_TOKEN : TOKEN).test(token)) throw new BadRequest('deviceToken');
      const timeFormat = oneOf(input.timeFormat, ['12h', '24h'] as const, 'timeFormat');
      const environment = oneOf(input.environment ?? 'production', ['production', 'sandbox'] as const, 'environment');
      // The push-to-start token comes with the registration once iOS issues it (iOS 17.2+), or once the Android app can
      // show the departure card; left out, the stored one stays.
      const startToken = input.startToken === undefined ? undefined : text(input.startToken, 'startToken', android ? FCM_TOKEN_MAX : 400);
      if (startToken !== undefined && !(android ? FCM_TOKEN : ACTIVITY_TOKEN).test(startToken)) throw new BadRequest('startToken');
      // The Lock Screen card switch (TT-264); left out, the stored choice stays.
      const liveActivities = input.liveActivities;
      if (liveActivities !== undefined && typeof liveActivities !== 'boolean') throw new BadRequest('liveActivities');
      await db
        .prepare(
          `INSERT INTO installations (id, device_token, environment, time_format, last_seen) VALUES (?, ?, ?, ?, ?)
           ON CONFLICT (id) DO UPDATE SET device_token = excluded.device_token, environment = excluded.environment,
             time_format = excluded.time_format, last_seen = excluded.last_seen`,
        )
        .bind(installation, stored(token), environment, timeFormat, now)
        .run();
      await db
        .prepare(android ? 'INSERT OR IGNORE INTO android_installations (installation_id) VALUES (?)' : 'DELETE FROM android_installations WHERE installation_id = ?')
        .bind(installation)
        .run();
      if (startToken !== undefined) {
        await db
          .prepare('INSERT INTO start_tokens (installation_id, token) VALUES (?, ?) ON CONFLICT (installation_id) DO UPDATE SET token = excluded.token')
          .bind(installation, stored(startToken))
          .run();
      }
      if (liveActivities === false) await turnCardsOff(db, installation);
      if (liveActivities === true) await db.prepare('DELETE FROM cards_off WHERE installation_id = ?').bind(installation).run();
      return noContent();
    }
    if (isActivities && method === 'PUT') {
      // The app started a before-departure activity, has its update token, or its ride took it over (TT-178).
      const input = await body(request);
      const tripId = text(input.tripId, 'tripId');
      const serviceDate = text(input.serviceDate, 'serviceDate');
      if (!DATE.test(serviceDate)) throw new BadRequest('serviceDate');
      const originId = text(input.originId, 'originId');
      const destinationId = text(input.destinationId, 'destinationId');
      // An iPhone card's update token, or an Android phone's FCM token (TT-300).
      const token = input.token === undefined ? null : text(input.token, 'token', FCM_TOKEN_MAX);
      if (token !== null && !ACTIVITY_TOKEN.test(token) && !FCM_TOKEN.test(token)) throw new BadRequest('token');
      const handedOff = input.handedOff === undefined ? false : input.handedOff;
      if (typeof handedOff !== 'boolean') throw new BadRequest('handedOff');
      // The app was in front as the train left (TT-231): the question comes with no alert and no notification.
      const asked = input.asked === undefined ? false : input.asked;
      if (typeof asked !== 'boolean') throw new BadRequest('asked');
      // The app ended the card because its alert was removed or switched off (TT-240, D118).
      const removed = input.removed === undefined ? false : input.removed;
      if (typeof removed !== 'boolean') throw new BadRequest('removed');
      // The app's automatic-ride watch holds the question's buzz while it decides, or lets it go (TT-242, D120).
      const holds = input.holds;
      if (holds !== undefined && typeof holds !== 'boolean') throw new BadRequest('holds');
      // A ride the app followed ended this card, and is over: the server starts the card again (TT-269).
      const restart = input.restart === undefined ? false : input.restart;
      if (typeof restart !== 'boolean') throw new BadRequest('restart');
      if (!(await touch(db, installation, now))) return json(404, { error: 'unknownInstallation' });
      const key = `${serviceDate}|${tripId}|${originId}|${destinationId}`;
      if (removed) {
        // The row stays, with no token: no cycle updates, ends or starts a card for the train while the rule's own DELETE
        // or paused save is still on its way. A rule saved switched on between its stations forgets the row, and the next
        // cycle starts a fresh card. A card the ride took over, or whose question went as a notification, stays as it is.
        await db
          .prepare(
            `UPDATE activities SET state = 'removed', token = NULL, version = version + 1
             WHERE installation_id = ? AND key = ? AND state IN ('started', 'asked', 'holding', 'ended')`,
          )
          .bind(installation, key)
          .run();
        return noContent();
      }
      if (restart && !handedOff) {
        // The row stays, with no token, so nothing pushes to the ended card; the next cycle forgets it while the train has
        // not left, and the usual start follows, or ends it when the train left during the ride. A card handed off to a
        // ride, answered No, removed with its alert or whose question went as a notification stays as it is.
        await db
          .prepare(
            `UPDATE activities SET state = 'restart', token = NULL, version = version + 1
             WHERE installation_id = ? AND key = ? AND state IN ('started', 'asked', 'holding', 'ended')`,
          )
          .bind(installation, key)
          .run();
        return noContent();
      }
      if (holds === false && !handedOff && !asked) {
        // The watch let go: only a held row changes, and none is made.
        await releaseHold(db, installation, key);
        return noContent();
      }
      const state = handedOff ? 'handedOff' : asked ? 'asked' : holds ? 'holding' : 'started';
      // An ended card stays ended, unless the app reports another token for the train: a new card is up (the alert was
      // switched on again inside its window, TT-240), and it gets the server's updates like the first. A removed card
      // takes what the app reports now: the app started the card again. A hold (TT-242) takes a started card whose question
      // has not gone yet (once it buzzed, a release would send it again), and `asked` a held one; a report with no `holds`
      // (a token report, the app's own card start) leaves a held card held. A card to start again after a ride (TT-269)
      // stays so until the app reports its own card (it started it again itself: the start report, then its token); a hold
      // or a silent question with no card behind it keeps it, or the train would get no card at all.
      await db
        .prepare(
          `INSERT INTO activities (installation_id, key, service_date, token, state) VALUES (?, ?, ?, ?, ?)
           ON CONFLICT (installation_id, key) DO UPDATE SET token = COALESCE(excluded.token, activities.token),
             state = CASE WHEN excluded.state = 'handedOff' THEN 'handedOff'
               WHEN activities.state = 'removed' THEN excluded.state
               WHEN activities.state = 'restart' THEN CASE WHEN excluded.token IS NOT NULL OR excluded.state = 'started' THEN excluded.state ELSE 'restart' END
               WHEN excluded.state = 'asked' AND activities.state IN ('started', 'holding') THEN 'asked'
               WHEN excluded.state = 'holding' AND activities.state = 'started'
                 AND (activities.shown IS NULL OR substr(activities.shown, -5) <> '|asks') THEN 'holding'
               WHEN activities.state = 'ended' AND excluded.token IS NOT NULL AND excluded.token IS NOT activities.token THEN 'started'
               ELSE activities.state END,
             version = activities.version + 1`,
        )
        .bind(installation, key, serviceDate, token === null ? null : stored(token), state)
        .run();
      return noContent();
    }
    if (path.length === 3 && method === 'DELETE') {
      await deleteInstallation(db, installation);
      return noContent();
    }
    if (path.length === 4 && !isActivities && method === 'GET') {
      if (!(await touch(db, installation, now))) return json(404, { error: 'unknownInstallation' });
      const rows = await db
        .prepare('SELECT * FROM rules WHERE installation_id = ? ORDER BY updated_at DESC')
        .bind(installation)
        .all<RuleRow>();
      return json(200, { rules: rows.results.map(ruleJSON) });
    }
    if (path.length === 5) {
      const rule = path[4];
      if (!RULE_ID.test(rule)) return json(400, { error: 'invalid', field: 'rule' });
      if (method === 'DELETE') {
        const removed = await db
          .prepare('SELECT origin_id, destination_id FROM rules WHERE installation_id = ? AND id = ?')
          .bind(installation, rule)
          .first<{ origin_id: string; destination_id: string }>();
        await db.prepare('DELETE FROM rules WHERE installation_id = ? AND id = ?').bind(installation, rule).run();
        if (removed) await releaseActivities(db, installation, removed.origin_id, removed.destination_id);
        await touch(db, installation, now);
        return noContent();
      }
      if (method === 'PUT') {
        const input = await body(request);
        const kind = oneOf(input.kind, ['trip', 'repeat'] as const, 'kind');
        const tripId = text(input.tripId, 'tripId');
        const serviceDate = text(input.serviceDate, 'serviceDate');
        if (!DATE.test(serviceDate)) throw new BadRequest('serviceDate');
        const line = text(input.line, 'line', 20);
        const departureAt = Date.parse(text(input.scheduledDeparture, 'scheduledDeparture', 40));
        if (Number.isNaN(departureAt)) throw new BadRequest('scheduledDeparture');
        const origin = station(input.origin, 'origin');
        const destination = station(input.destination, 'destination');
        let weekdays: number[] = [];
        if (kind === 'repeat') {
          const days = input.weekdays;
          if (!Array.isArray(days) || days.length === 0 || days.some((d) => !Number.isInteger(d) || d < 1 || d > 7)) {
            throw new BadRequest('weekdays');
          }
          weekdays = [...new Set(days as number[])].sort();
        }
        const paused = input.paused === undefined ? false : input.paused;
        if (typeof paused !== 'boolean') throw new BadRequest('paused');
        if (!(await touch(db, installation, now))) return json(404, { error: 'unknownInstallation' });

        // Saving again updates the same rule (no duplicates) and clears Review needed.
        await db
          .prepare(
            `INSERT INTO rules (installation_id, id, kind, trip_id, service_date, line, departure, origin_id, origin_name,
               destination_id, destination_name, weekdays, paused, state, no_train_date, updated_at)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'on', NULL, ?)
             ON CONFLICT (installation_id, id) DO UPDATE SET kind = excluded.kind, trip_id = excluded.trip_id,
               service_date = excluded.service_date, line = excluded.line, departure = excluded.departure,
               origin_id = excluded.origin_id, origin_name = excluded.origin_name,
               destination_id = excluded.destination_id, destination_name = excluded.destination_name,
               weekdays = excluded.weekdays, paused = excluded.paused, state = 'on', no_train_date = NULL,
               updated_at = excluded.updated_at`,
          )
          .bind(
            installation,
            rule,
            kind,
            tripId,
            serviceDate,
            line,
            gtfsSeconds(serviceDate, departureAt),
            origin.id,
            origin.name,
            destination.id,
            destination.name,
            weekdays.join(','),
            paused ? 1 : 0,
            now,
          )
          .run();
        if (paused) await releaseActivities(db, installation, origin.id, destination.id);
        else await forgetRemovedActivities(db, installation, { kind, serviceDate, tripId, originId: origin.id, destinationId: destination.id });
        const row = await db
          .prepare('SELECT * FROM rules WHERE installation_id = ? AND id = ?')
          .bind(installation, rule)
          .first<RuleRow>();
        return json(200, ruleJSON(row!));
      }
    }
    return json(405, { error: 'methodNotAllowed' });
  } catch (error) {
    if (error instanceof BadRequest) return json(400, { error: 'invalid', field: error.message });
    throw error;
  }
}
