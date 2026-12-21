// Train Times alert server (TT-140, D38): a Cloudflare Worker with a D1 database, on the Workers Free plan (D43).
// - fetch: the app's API (src/api.ts), feedback (src/feedback.ts), GO's live feeds and platforms relayed to the app
//   (src/relay.ts, src/platforms.ts), a shared train's page on traintimes.ca (src/ride.ts) and the daily timetable upload
//   from GitHub Actions (src/upload.ts).
// - every minute: the monitoring cycle (src/monitor.ts).
// - daily: retention.

import { handleRequest } from './api.ts';
import { handleFeedback } from './feedback.ts';
import { ApnsClient } from './apns.ts';
import { FcmClient, parseServiceAccount } from './fcm.ts';
import { applyRetention, monitor, type Platform, type Sender } from './monitor.ts';
import { decodeFeed } from './realtime.ts';
import { downloadNextService, downloadUnionDepartures, handlePlatforms, PlatformRelay } from './platforms.ts';
import { downloadFeed, FeedRelay, handleLive, vehiclesOf } from './relay.ts';
import { handleRide } from './ride.ts';
import { GITHUB_JWKS_URL, handleTimetableUpload, type JWKS } from './upload.ts';

export interface Env {
  DB: D1Database;
  /** The app's bundle id, the APNs topic. */
  APNS_TOPIC: string;
  /** Secrets (`wrangler secret put`): the APNs .p8 key's text, its key id and the Apple Developer team id. */
  APNS_KEY?: string;
  APNS_KEY_ID?: string;
  APNS_TEAM_ID?: string;
  /**
   * Secret, the Firebase project's service account key file (its JSON), for Android phones (TT-300, D162). Set by Grigor in
   * Cloudflare, never in the repo or a chat. Without it Android installations are stored but nothing is sent to them.
   */
  FCM_SERVICE_ACCOUNT?: string;
  /** Where GO's GTFS-realtime feeds live: `TripUpdates`, `Alerts` and `VehiclePosition` are resolved against it. */
  GO_FEEDS_URL: string;
  /** Secret, the Metrolinx key. Only this Worker holds it (D88); without it GO is never called and nothing is sent. */
  METROLINX_API_KEY?: string;
  /** The only workflow allowed to upload timetables, as its GitHub OIDC token names it (D43). */
  TIMETABLE_WORKFLOW: string;
}

/** The daily schedule in wrangler.toml; the other is every minute. */
const DAILY = '17 8 * * *';

let apns: ApnsClient | null = null;

/** One client per isolate, so its provider token is reused between cycles. */
function apnsClient(env: Env): ApnsClient | null {
  if (!env.APNS_KEY || !env.APNS_KEY_ID || !env.APNS_TEAM_ID) return null;
  if (apns?.config.keyId !== env.APNS_KEY_ID) {
    apns = new ApnsClient({ key: env.APNS_KEY, keyId: env.APNS_KEY_ID, teamId: env.APNS_TEAM_ID, topic: env.APNS_TOPIC });
  }
  return apns;
}

let fcm: { secret: string; client: FcmClient | null } | null = null;

/** One FCM client per isolate, so its access token is reused between cycles; null while the secret is missing or bad. */
function fcmClient(env: Env): FcmClient | null {
  if (!env.FCM_SERVICE_ACCOUNT) return null;
  if (fcm?.secret !== env.FCM_SERVICE_ACCOUNT) {
    const account = parseServiceAccount(env.FCM_SERVICE_ACCOUNT);
    fcm = { secret: env.FCM_SERVICE_ACCOUNT, client: account ? new FcmClient(account) : null };
  }
  return fcm.client;
}

/** A sender that counts what its platform's service took, for the cycle's log line. */
function counted(sender: Sender, platform: Platform, sent: Record<Platform, number>): Sender {
  const count = (result: Awaited<ReturnType<Sender['send']>>) => {
    if (result === 'sent') sent[platform]++;
    return result;
  };
  return {
    send: async (push, now) => count(await sender.send(push, now)),
    sendLiveActivity: async (push, now) => count(await sender.sendLiveActivity(push, now)),
  };
}

let relay: FeedRelay | null = null;

/** One relay per isolate, so its copies in memory serve every request the isolate takes. */
function feedRelay(env: Env): FeedRelay {
  relay ??= new FeedRelay({
    download: (feed) => downloadFeed(fetch, env.GO_FEEDS_URL, env.METROLINX_API_KEY, feed),
    cache: caches.default,
    now: Date.now,
  });
  return relay;
}

let platforms: PlatformRelay | null = null;

/** One platform relay per isolate (TT-225), like the feeds. */
function platformRelay(env: Env): PlatformRelay {
  platforms ??= new PlatformRelay({
    download: (stop) => downloadNextService(fetch, env.GO_FEEDS_URL, env.METROLINX_API_KEY, stop),
    union: () => downloadUnionDepartures(fetch, env.GO_FEEDS_URL, env.METROLINX_API_KEY),
    cache: caches.default,
    now: Date.now,
  });
  return platforms;
}

async function githubKeys(): Promise<JWKS> {
  const response = await fetch(GITHUB_JWKS_URL);
  if (!response.ok) throw new Error(`GitHub JWKS ${response.status}`);
  return response.json();
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    try {
      const pathname = new URL(request.url).pathname;
      const live = await handleLive(request, feedRelay(env));
      if (live) return live;
      const platformBoard = await handlePlatforms(request, platformRelay(env));
      if (platformBoard) return platformBoard;
      if (pathname === '/v1/feedback') return await handleFeedback(request, env.DB, Date.now());
      if (pathname === '/v1/ride') {
        const tripUpdates = () => feedRelay(env).get('TripUpdates');
        return await handleRide(request, { db: env.DB, tripUpdates, cache: caches.default, now: Date.now() });
      }
      if (pathname.startsWith('/v1/timetables/')) {
        return await handleTimetableUpload(request, env.DB, Date.now(), env.TIMETABLE_WORKFLOW, githubKeys);
      }
      return await handleRequest(request, env.DB, Date.now());
    } catch (error) {
      console.error(error);
      return new Response(JSON.stringify({ error: 'server' }), { status: 500, headers: { 'content-type': 'application/json' } });
    }
  },

  async scheduled(controller: ScheduledController, env: Env): Promise<void> {
    if (controller.cron === DAILY) {
      await applyRetention(env.DB, Date.now());
      return;
    }
    const apnsSender = apnsClient(env);
    if (!apnsSender) console.warn('APNS_KEY, APNS_KEY_ID or APNS_TEAM_ID is not set; no iPhone gets anything.');
    // Android phones (TT-300): idle until FCM_SERVICE_ACCOUNT is set, without a word each minute (README.md).
    const fcmSender = fcmClient(env);
    if (!apnsSender && !fcmSender) return;
    const pushes: Record<Platform, number> = { ios: 0, android: 0 };
    const sent = await monitor({ db: env.DB,
      apns: apnsSender ? counted(apnsSender, 'ios', pushes) : undefined,
      fcm: fcmSender ? counted(fcmSender, 'android', pushes) : undefined,
      feed: async (trips) => {
        const snapshot = await feedRelay(env).get('TripUpdates');
        try {
          return snapshot ? decodeFeed(snapshot.bytes, trips) : null;
        } catch (error) {
          console.warn('TripUpdates decode failed', error);
          return null;
        }
      },
      // Boarding at the platform (TT-233): the same copies the app reads through the relays, one decode per snapshot.
      positions: async () => {
        const snapshot = await feedRelay(env).get('VehiclePosition');
        try {
          return snapshot ? vehiclesOf(snapshot) : null;
        } catch (error) {
          console.warn('VehiclePosition decode failed', error);
          return null;
        }
      },
      platforms: (stop) => platformRelay(env).get(stop),
      now: Date.now() });
    // Every push the services took, alerts and card pushes alike, by platform (TT-300).
    if (pushes.ios + pushes.android > 0) console.log(`Sent ${sent.length} alerts; pushes by platform: iOS ${pushes.ios}, Android ${pushes.android}`);
  },
} satisfies ExportedHandler<Env>;
