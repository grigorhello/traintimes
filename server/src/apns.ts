// Sends visible notifications through APNs with token-based auth (a .p8 key, ES256 provider token).

export type ApnsEnvironment = 'production' | 'sandbox';

export interface ApnsConfig {
  /** The .p8 key's PEM text. A secret, set with `wrangler secret put APNS_KEY`, never committed. */
  key: string;
  keyId: string;
  teamId: string;
  /** The app's bundle id. */
  topic: string;
}

export interface Push {
  token: string;
  environment: ApnsEnvironment;
  title: string;
  body: string;
  /** Epoch milliseconds after which APNs drops the notification instead of delivering it late. */
  expiration: number;
  /** Custom keys beside `aps`: trip id, service date and the rule's origin and destination ids for the deep link (rule 10),
   * and the alert's kind (delay, recovery, cancelled, skipped) for the Alerts tab's icons (TT-143). */
  data: Record<string, string>;
  /** The notification's category, for its actions: `depart.question` has Yes and No (TT-231). */
  category?: string;
}

/** A Live Activity push (TT-178): start, update or end, to a push-to-start token or an activity's update token. */
export interface LiveActivityPush {
  token: string;
  environment: ApnsEnvironment;
  /** The whole body, `aps` with `event`, `content-state` and the rest (src/activity.ts). */
  payload: object;
  /** Epoch milliseconds after which APNs drops it. */
  expiration: number;
  /**
   * The card's train, as its activity row's key: service date, trip id, origin and destination joined by `|`. APNs needs
   * none (each card has its own token); an Android phone has one token for every card, so FCM sends it (TT-300).
   */
  key?: string;
}

/**
 * - sent: APNs accepted it.
 * - unregistered: 410, the app is no longer on the device, so its installation is removed (rule 9).
 * - badToken: the token is not valid for this app or environment; it is cleared until the app registers again.
 * - retry: a temporary failure (network, 429, 5xx, expired provider token); the next cycle tries again.
 * - failed: rejected for another reason, logged and not retried.
 */
export type PushResult = 'sent' | 'unregistered' | 'badToken' | 'retry' | 'failed';

const HOSTS: Record<ApnsEnvironment, string> = {
  production: 'https://api.push.apple.com',
  sandbox: 'https://api.sandbox.push.apple.com',
};

/** Apple accepts a provider token for an hour and asks for a new one no more than every 20 min. */
const TOKEN_LIFETIME_MS = 50 * 60_000;

function base64url(bytes: Uint8Array): string {
  let binary = '';
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function pemToDer(pem: string): Uint8Array {
  const base64 = pem.replace(/-----[^-]+-----/g, '').replace(/\s+/g, '');
  return Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
}

export class ApnsClient {
  config: ApnsConfig;
  fetch: typeof fetch;
  private token: { value: string; issuedAt: number } | null = null;

  constructor(config: ApnsConfig, fetchImpl: typeof fetch = (input, init) => fetch(input, init)) {
    this.config = config;
    this.fetch = fetchImpl;
  }

  /** The ES256 provider token (JWT), reused for 50 min. */
  async providerToken(now: number): Promise<string> {
    if (this.token && now - this.token.issuedAt < TOKEN_LIFETIME_MS) return this.token.value;
    const encode = (value: object) => base64url(new TextEncoder().encode(JSON.stringify(value)));
    const input = `${encode({ alg: 'ES256', kid: this.config.keyId })}.${encode({ iss: this.config.teamId, iat: Math.floor(now / 1000) })}`;
    const key = await crypto.subtle.importKey(
      'pkcs8',
      pemToDer(this.config.key),
      { name: 'ECDSA', namedCurve: 'P-256' },
      false,
      ['sign'],
    );
    // WebCrypto signs ECDSA in the raw r || s form that JWS ES256 expects.
    const signature = await crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, key, new TextEncoder().encode(input));
    const value = `${input}.${base64url(new Uint8Array(signature))}`;
    this.token = { value, issuedAt: now };
    return value;
  }

  async send(push: Push, now: number): Promise<PushResult> {
    // Default sound and interruption level; no critical or time-sensitive alerts in v1.
    return this.post(push.token, push.environment, 'alert', this.config.topic, push.expiration, now, {
      aps: { alert: { title: push.title, body: push.body }, sound: 'default', ...(push.category ? { category: push.category } : {}) },
      ...push.data,
    });
  }

  /** A Live Activity push: its own push type and topic, priority 10 (TT-178). */
  async sendLiveActivity(push: LiveActivityPush, now: number): Promise<PushResult> {
    const topic = `${this.config.topic}.push-type.liveactivity`;
    return this.post(push.token, push.environment, 'liveactivity', topic, push.expiration, now, push.payload);
  }

  private async post(
    token: string,
    environment: ApnsEnvironment,
    pushType: 'alert' | 'liveactivity',
    topic: string,
    expiration: number,
    now: number,
    body: object,
  ): Promise<PushResult> {
    let response: Response;
    try {
      response = await this.fetch(`${HOSTS[environment]}/3/device/${token}`, {
        method: 'POST',
        headers: {
          authorization: `bearer ${await this.providerToken(now)}`,
          'apns-topic': topic,
          'apns-push-type': pushType,
          'apns-priority': '10',
          'apns-expiration': String(Math.floor(expiration / 1000)),
        },
        body: JSON.stringify(body),
      });
    } catch (error) {
      console.warn('APNs request failed', error);
      return 'retry';
    }
    if (response.status === 200) return 'sent';
    const reason = await response
      .json()
      .then((body) => (body as { reason?: string }).reason ?? '')
      .catch(() => '');
    console.warn(`APNs ${response.status} ${reason}`);
    if (response.status === 410) return 'unregistered';
    if (reason === 'BadDeviceToken' || reason === 'DeviceTokenNotForTopic') return 'badToken';
    if (reason === 'ExpiredProviderToken') {
      this.token = null;
      return 'retry';
    }
    if (response.status === 429 || response.status >= 500) return 'retry';
    return 'failed';
  }
}
