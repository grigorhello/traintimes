// Feedback and questions from the app (TT-202, D85) and from traintimes.ca's "Say hello" form (TT-280, D148). Stored in
// D1; read them in the Cloudflare dashboard (D1 › traintimes-alerts › feedback) or with `wrangler d1 execute`. No account
// or installation id: the message, an optional reply email, and the app version, iPhone model and iOS version.
//
//   POST /v1/feedback   { kind: 'feedback' | 'question' | 'android' | 'launch', message, email?, appVersion, device, osVersion }
//
// The website sends `appVersion: 'web'`, `osVersion: 'web'` and `device` 'iPhone', 'Android' or 'Computer'. Its
// "Email me when Android is ready" tick sends `kind: 'android'`, and before the app is out an iPhone or computer visitor's
// "Email me when Train Times is on the App Store" sends `kind: 'launch'` (TT-281, D149); both need an email and may
// come with no message (stored as ''). Only the website's two origins get CORS headers, so no other site can post from a visitor's browser.

const MAX_MESSAGE = 2000;
/** All messages a day, against a script flooding the table on the free plan. */
export const DAILY_CAP = 300;
const DAY = 86_400_000;

/** traintimes.ca's origins (TT-280, D148). */
export const WEB_ORIGINS = ['https://traintimes.ca', 'https://www.traintimes.ca'];

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
}

/** The response with CORS headers when the request comes from the website; unchanged for the app. */
function withCORS(request: Request, response: Response): Response {
  const origin = request.headers.get('origin');
  if (!origin || !WEB_ORIGINS.includes(origin)) return response;
  const headers = new Headers(response.headers);
  headers.set('access-control-allow-origin', origin);
  headers.set('vary', 'origin');
  if (request.method === 'OPTIONS') {
    headers.set('access-control-allow-methods', 'POST');
    headers.set('access-control-allow-headers', 'content-type');
    headers.set('access-control-max-age', '86400');
  }
  return new Response(response.body, { status: response.status, headers });
}

class Invalid extends Error {}

function field(value: unknown, name: string, max: number, optional = false): string | null {
  if (optional && (value === undefined || value === null || value === '')) return null;
  if (typeof value !== 'string' || !value.trim() || value.length > max) throw new Invalid(name);
  return value.trim();
}

export async function handleFeedback(request: Request, db: D1Database, now: number): Promise<Response> {
  return withCORS(request, await store(request, db, now));
}

async function store(request: Request, db: D1Database, now: number): Promise<Response> {
  if (request.method === 'OPTIONS') return new Response(null, { status: 204 });
  if (request.method !== 'POST') return json(405, { error: 'method' });
  const input = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  if (!input || typeof input !== 'object' || Array.isArray(input)) return json(400, { error: 'invalid', field: 'body' });
  let row: (string | null)[];
  try {
    const kind = input.kind;
    if (kind !== 'feedback' && kind !== 'question' && kind !== 'android' && kind !== 'launch') throw new Invalid('kind');
    const android = kind === 'android' || kind === 'launch';
    const message = field(input.message, 'message', MAX_MESSAGE, android) ?? '';
    const email = field(input.email, 'email', 200, !android);
    if (email !== null && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new Invalid('email');
    row = [kind, message, email, field(input.appVersion, 'appVersion', 40), field(input.device, 'device', 40), field(input.osVersion, 'osVersion', 20)];
  } catch (error) {
    if (error instanceof Invalid) return json(400, { error: 'invalid', field: error.message });
    throw error;
  }
  const today = await db.prepare('SELECT COUNT(*) AS count FROM feedback WHERE created_at > ?').bind(now - DAY).first<{ count: number }>();
  if ((today?.count ?? 0) >= DAILY_CAP) return json(429, { error: 'busy' });
  await db
    .prepare('INSERT INTO feedback (created_at, kind, message, email, app_version, device, os_version) VALUES (?, ?, ?, ?, ?, ?, ?)')
    .bind(now, ...row)
    .run();
  return new Response(null, { status: 204 });
}
