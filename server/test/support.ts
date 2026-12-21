// Test helpers: an in-memory D1 over node:sqlite with the real schema, a fake APNs (and FCM), and the repo's sample feeds.

import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { DatabaseSync, type SQLInputValue } from 'node:sqlite';
import type { LiveActivityPush, Push, PushResult } from '../src/apns.ts';
import { saveTimetable } from '../src/monitor.ts';
import { decodeFeed, type Feed } from '../src/realtime.ts';
import { importTimetables } from '../src/timetable.ts';

const repo = join(import.meta.dirname, '..', '..');

export function repoFile(path: string): Uint8Array {
  return new Uint8Array(readFileSync(join(repo, path)));
}

/** The TT-131 sample TripUpdates feeds: Lakeshore West at Oakville, Monday Nov 9, 2026, 7:00 to 7:02 AM. */
export function sampleFeed(time: '0700' | '0701' | '0702'): Feed {
  return decodeFeed(repoFile(`Tests/UnitTests/Core/Realtime/tripupdates-${time}.pb`));
}

/** The TT-130 sample GTFS: Lakeshore West and Kitchener trips on Nov 8, 9 and 27, 2026. */
export const sampleGTFS = () => repoFile('Tests/UnitTests/Core/GTFS/go-gtfs-sample.zip');

/** Stores the sample timetable for these dates, as the daily upload would (D43). */
export async function saveSampleTimetables(db: D1Database, dates: string[]): Promise<void> {
  for (const [date, trips] of await importTimetables(sampleGTFS(), dates)) {
    if (Object.keys(trips).length > 0) await saveTimetable(db, date, JSON.stringify(trips), Date.parse('2026-11-09T08:40:00Z'));
  }
}

// A small protobuf writer for VehiclePosition samples (the TT-131 samples have no positions).
const varint = (n: number): number[] => {
  const out: number[] = [];
  while (n > 0x7f) {
    out.push((n % 128) | 0x80);
    n = Math.floor(n / 128);
  }
  out.push(n);
  return out;
};
const bytesField = (number: number, value: number[] | string) => {
  const data = typeof value === 'string' ? [...new TextEncoder().encode(value)] : value;
  return [...varint((number << 3) | 2), ...varint(data.length), ...data];
};
const varintField = (number: number, value: number) => [...varint(number << 3), ...varint(value)];
const floatField = (number: number, value: number) => {
  const view = new DataView(new ArrayBuffer(4));
  view.setFloat32(0, value, true);
  return [...varint((number << 3) | 5), ...new Uint8Array(view.buffer)];
};

/** One train of a VehiclePosition feed, on Nov 9: `status` 1 is STOPPED_AT, null leaves it out; `time` in epoch ms. */
export function vehicle(id: string, trip: string, route: string, lat: number, lon: number, status: number | null, time: number): number[] {
  const descriptor = [...bytesField(1, trip), ...bytesField(3, '20261109'), ...bytesField(5, route)];
  const position = [...floatField(1, lat), ...floatField(2, lon), ...floatField(3, 90)];
  const vp = [
    ...bytesField(1, descriptor),
    ...bytesField(2, position),
    ...(status === null ? [] : varintField(4, status)),
    ...varintField(5, time / 1000),
    ...bytesField(8, [...bytesField(1, 'V1')]),
  ];
  return bytesField(2, [...bytesField(1, id), ...bytesField(4, vp)]);
}

/** A GTFS-realtime `FeedMessage` written at `time` (epoch ms) with these entities. */
export function feedMessage(time: number, entities: number[][] = []): Uint8Array {
  return new Uint8Array([...bytesField(1, [...bytesField(1, '2.0'), ...varintField(3, time / 1000)]), ...entities.flat()]);
}

/** Epoch ms of a Toronto wall-clock time on Monday Nov 9, 2026 (EST, UTC-5). */
export function at(hhmm: string, date = '2026-11-09'): number {
  const [h, m, s = '0'] = hhmm.split(':');
  return Date.parse(`${date}T00:00:00Z`) + ((Number(h) + 5) * 3600 + Number(m) * 60 + Number(s)) * 1000;
}

/** A D1 database in memory with `schema.sql` applied. Enough of the D1 API for the server. */
export function memoryD1(): D1Database {
  const sqlite = new DatabaseSync(':memory:');
  sqlite.exec(readFileSync(join(repo, 'server', 'schema.sql'), 'utf8'));
  const statement = (sql: string, params: SQLInputValue[] = []) => ({
    bind: (...values: SQLInputValue[]) => statement(sql, values),
    first: async <T>() => {
      const row = sqlite.prepare(sql).get(...params);
      return (row ? { ...row } : null) as T | null;
    },
    all: async <T>() => ({ results: sqlite.prepare(sql).all(...params).map((row) => ({ ...row })) as T[], success: true, meta: {} }),
    run: async () => {
      const result = sqlite.prepare(sql).run(...params);
      return { results: [], success: true, meta: { changes: Number(result.changes) } };
    },
  });
  return {
    prepare: (sql: string) => statement(sql),
    batch: async (statements: { run(): Promise<unknown> }[]) => {
      sqlite.exec('BEGIN');
      try {
        const results = [];
        for (const s of statements) results.push(await s.run());
        sqlite.exec('COMMIT');
        return results;
      } catch (error) {
        sqlite.exec('ROLLBACK');
        throw error;
      }
    },
  } as unknown as D1Database;
}

/** Records every push and answers with `result` (or the next queued answer). */
export class FakeApns {
  pushes: Push[] = [];
  answers: PushResult[] = [];
  result: PushResult = 'sent';

  async send(push: Push): Promise<PushResult> {
    this.pushes.push(push);
    return this.answers.shift() ?? this.result;
  }

  /** Live Activity pushes (TT-178), answered from the same queue. */
  activityPushes: LiveActivityPush[] = [];

  async sendLiveActivity(push: LiveActivityPush): Promise<PushResult> {
    this.activityPushes.push(push);
    return this.answers.shift() ?? this.result;
  }
}

export const INSTALLATION = '6f1c2a9e-3b4d-4c5e-9f60-718293a4b5c6';
export const TOKEN = 'a'.repeat(64);
/** An Android phone's FCM registration token (TT-300): case-sensitive, with a colon. */
export const FCM_TOKEN = `cX9dQ2-zR_k:APA91b${'Hq7Lm2'.repeat(24)}`;

/** Calls the API the way the app does. */
export async function call(
  handler: (request: Request) => Promise<Response>,
  method: string,
  path: string,
  body?: unknown,
): Promise<{ status: number; json: any }> {
  const response = await handler(
    new Request(`https://alerts.traintimes.ca${path}`, {
      method,
      body: body === undefined ? undefined : JSON.stringify(body),
      headers: { 'content-type': 'application/json' },
    }),
  );
  const text = await response.text();
  return { status: response.status, json: text ? JSON.parse(text) : null };
}
