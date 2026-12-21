// Sends to Android phones through Firebase Cloud Messaging's HTTP v1 API (TT-300), beside APNs: the same alerts, departure
// card pushes and "On board?" question, as high-priority data messages the app turns into its own notifications.
//
// Signs in with the Firebase project's service account (the secret FCM_SERVICE_ACCOUNT, its JSON key file, never in the
// repo): an RS256 JWT exchanged for an OAuth access token, kept about 55 min, so a run makes that exchange at most once.

import type { LiveActivityPush, Push, PushResult } from './apns.ts';

/** The fields of a service account's JSON key file the sender reads. */
export interface ServiceAccount {
  project_id: string;
  client_email: string;
  /** The PKCS #8 RSA key's PEM text. */
  private_key: string;
  token_uri: string;
}

const SCOPE = 'https://www.googleapis.com/auth/firebase.messaging';
const TOKEN_URI = 'https://oauth2.googleapis.com/token';
/** Google's access tokens last an hour; one is used for 55 min at most. */
const TOKEN_LIFETIME_MS = 55 * 60_000;
/** After a failed sign-in, sends answer `retry` for a minute without asking again, so a run asks at most once. */
const SIGN_IN_PAUSE_MS = 60_000;

/** The secret's JSON, or null (with a warning, never the value) when it is not a service account's key file. */
export function parseServiceAccount(secret: string): ServiceAccount | null {
  try {
    const value = JSON.parse(secret) as Partial<ServiceAccount>;
    if (typeof value.project_id === 'string' && typeof value.client_email === 'string' && typeof value.private_key === 'string') {
      return { project_id: value.project_id, client_email: value.client_email, private_key: value.private_key, token_uri: value.token_uri ?? TOKEN_URI };
    }
  } catch {
    // Reported below.
  }
  console.warn('FCM_SERVICE_ACCOUNT is not a service account key file (project_id, client_email, private_key); Android phones get nothing.');
  return null;
}

function base64url(bytes: Uint8Array): string {
  let binary = '';
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function pemToDer(pem: string): Uint8Array {
  const base64 = pem.replace(/-----[^-]+-----/g, '').replace(/\s+/g, '');
  return Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
}

/** FCM's time to live: until the push's expiration, as APNs drops a late one. */
function ttl(expiration: number, now: number): string {
  return `${Math.max(0, Math.ceil((expiration - now) / 1000))}s`;
}

/** FCM's data values are strings only: anything else is written as JSON. */
function strings(values: Record<string, unknown>): Record<string, string> {
  const data: Record<string, string> = {};
  for (const [key, value] of Object.entries(values)) {
    if (value === undefined || value === null) continue;
    data[key] = typeof value === 'string' ? value : JSON.stringify(value);
  }
  return data;
}

/**
 * A departure card push (`src/activity.ts` writes it for APNs) as FCM data: `type: card`, the event, the content state as
 * the iPhone's card reads it (JSON), its times in seconds since 1970, the start's attributes, the alert's title when the
 * push alerts (time to board, the question), and the card's train (`key`: service date, trip, origin and destination).
 */
export function cardData(push: LiveActivityPush): Record<string, string> {
  const aps = (push.payload as { aps?: Record<string, unknown> }).aps ?? {};
  const alert = aps.alert as { title?: string; body?: string } | undefined;
  const [serviceDate, tripId, originId, destinationId] = (push.key ?? '').split('|');
  return strings({
    type: 'card',
    event: aps.event,
    tripId,
    serviceDate,
    originId,
    destinationId,
    state: aps['content-state'],
    timestamp: aps.timestamp === undefined ? undefined : String(aps.timestamp),
    staleDate: aps['stale-date'] === undefined ? undefined : String(aps['stale-date']),
    dismissalDate: aps['dismissal-date'] === undefined ? undefined : String(aps['dismissal-date']),
    attributes: aps.attributes,
    title: alert?.title,
    body: alert?.title === undefined ? undefined : (alert.body ?? ''),
  });
}

/**
 * - sent: FCM took it.
 * - unregistered: UNREGISTERED, the app is no longer on the phone, so its installation is removed (as APNs' 410).
 * - badToken: the token is not one of this project's (INVALID_ARGUMENT naming the token, SENDER_ID_MISMATCH).
 * - retry: the network, 401 (a new sign-in), 429 or 5xx, or the sign-in failed; the next cycle tries again.
 * - failed: rejected for another reason, logged and not retried.
 */
export class FcmClient {
  account: ServiceAccount;
  fetch: typeof fetch;
  private token: { value: string; until: number } | null = null;
  private signInFailedAt = -Infinity;

  constructor(account: ServiceAccount, fetchImpl: typeof fetch = (input, init) => fetch(input, init)) {
    this.account = account;
    this.fetch = fetchImpl;
  }

  /** The RS256 JWT the service account signs, for the OAuth token exchange. */
  async assertion(now: number): Promise<string> {
    const encode = (value: object) => base64url(new TextEncoder().encode(JSON.stringify(value)));
    const iat = Math.floor(now / 1000);
    const input = `${encode({ alg: 'RS256', typ: 'JWT' })}.${encode({ iss: this.account.client_email, scope: SCOPE, aud: this.account.token_uri, iat, exp: iat + 3600 })}`;
    const key = await crypto.subtle.importKey('pkcs8', pemToDer(this.account.private_key), { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
    const signature = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, new TextEncoder().encode(input));
    return `${input}.${base64url(new Uint8Array(signature))}`;
  }

  /** The OAuth access token, reused until 55 min (or its own lifetime less 5 min) have passed; null when signing in fails. */
  async accessToken(now: number): Promise<string | null> {
    if (this.token && now < this.token.until) return this.token.value;
    if (now - this.signInFailedAt < SIGN_IN_PAUSE_MS) return null;
    try {
      const response = await this.fetch(this.account.token_uri, {
        method: 'POST',
        headers: { 'content-type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: await this.assertion(now) }).toString(),
      });
      const body = (await response.json().catch(() => ({}))) as { access_token?: string; expires_in?: number; error?: string };
      if (!response.ok || !body.access_token) throw new Error(`sign-in ${response.status} ${body.error ?? ''}`);
      const lifetime = Math.min(TOKEN_LIFETIME_MS, ((body.expires_in ?? 3600) - 300) * 1000);
      this.token = { value: body.access_token, until: now + lifetime };
      return this.token.value;
    } catch (error) {
      console.warn('FCM sign-in failed', error);
      this.signInFailedAt = now;
      return null;
    }
  }

  /** An alert or the departure question: `type: alert` with the iPhone's title and body, its category and deep-link keys. */
  async send(push: Push, now: number): Promise<PushResult> {
    const data = strings({ type: 'alert', title: push.title, body: push.body, category: push.category, ...push.data });
    return this.post(push.token, data, push.expiration, now);
  }

  /** A departure card's start, update or end (`cardData`). */
  async sendLiveActivity(push: LiveActivityPush, now: number): Promise<PushResult> {
    return this.post(push.token, cardData(push), push.expiration, now);
  }

  private async post(token: string, data: Record<string, string>, expiration: number, now: number): Promise<PushResult> {
    const access = await this.accessToken(now);
    if (!access) return 'retry';
    let response: Response;
    try {
      response = await this.fetch(`https://fcm.googleapis.com/v1/projects/${this.account.project_id}/messages:send`, {
        method: 'POST',
        headers: { authorization: `Bearer ${access}`, 'content-type': 'application/json' },
        body: JSON.stringify({ message: { token, data, android: { priority: 'HIGH', ttl: ttl(expiration, now) } } }),
      });
    } catch (error) {
      console.warn('FCM request failed', error);
      return 'retry';
    }
    if (response.status === 200) return 'sent';
    const error = await response
      .json()
      .then((body) => (body as { error?: { message?: string; status?: string; details?: { errorCode?: string }[] } }).error ?? {})
      .catch(() => ({}) as { message?: string; status?: string; details?: { errorCode?: string }[] });
    const code = error.details?.find((detail) => detail.errorCode)?.errorCode ?? error.status ?? '';
    console.warn(`FCM ${response.status} ${code}`);
    if (code === 'UNREGISTERED') return 'unregistered';
    if (code === 'SENDER_ID_MISMATCH') return 'badToken';
    if (code === 'INVALID_ARGUMENT' && /registration token/i.test(error.message ?? '')) return 'badToken';
    if (response.status === 401) {
      this.token = null;
      return 'retry';
    }
    if (response.status === 429 || response.status >= 500) return 'retry';
    return 'failed';
  }
}
