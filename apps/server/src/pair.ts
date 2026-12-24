import type { Context } from 'hono';
import { type DB, get, run } from './db.ts';

/**
 * Pairing codes (`KEEP1-` + base64url of {u: address, t: token, i/s: Cloudflare Access service token}), made here so that one can never leave out what the
 * phone needs. A browser passes Cloudflare Access with the person's own sign-in and so never knows the service token; a code made from what the browser
 * knew was silently useless behind Access. The service token is kept per account and tried against the address before the code is handed out.
 */
export interface Access { id: string; secret: string }

export const getAccess = (db: DB, userId: number): Access => {
  const r = get(db, 'select access_id, access_secret from users where id = ?', userId);
  return { id: r?.access_id ?? '', secret: r?.access_secret ?? '' };
};
export const setAccess = (db: DB, userId: number, a: Access) => run(db, 'update users set access_id = ?, access_secret = ? where id = ?', a.id, a.secret, userId);

/** Did this request come through Cloudflare Access? (it adds these to everything it lets through) */
export const cameThroughAccess = (c: Context) => !!(c.req.header('cf-access-jwt-assertion') || c.req.header('cf-access-authenticated-user-email'));

export function pairCode(address: string, token: string, a: Access): string {
  return 'KEEP1-' + Buffer.from(JSON.stringify({ u: address, t: token, ...(a.id && a.secret ? { i: a.id, s: a.secret } : {}) })).toString('base64url');
}

/** http(s)://host[:port] with nothing after it, or null */
export function cleanAddress(v: unknown): string | null {
  try { const u = new URL(String(v ?? '').trim()); return /^https?:$/.test(u.protocol) && u.host && !u.username ? u.origin : null; } catch { return null; }
}

/**
 * Asks the address for its health the way a phone would. `refused`: Cloudflare Access answered instead of TurboKeep (a wrong, rotated or not allowed service
 * token). `unknown`: no usable answer from here, which does not mean the phone will not reach it. Only what kind of answer it was is ever told.
 */
export async function tryAddress(address: string, a: Access): Promise<'ok' | 'refused' | 'unknown'> {
  try {
    const headers: Record<string, string> = a.id && a.secret ? { 'CF-Access-Client-Id': a.id, 'CF-Access-Client-Secret': a.secret } : {};
    const r = await fetch(`${address}/api/health`, { headers, redirect: 'manual', signal: AbortSignal.timeout(8000) });
    if (r.status === 200) return ((await r.json().catch(() => null)) as { ok?: boolean } | null)?.ok === true ? 'ok' : 'unknown';
    const to = r.headers.get('location') ?? '';
    return r.status === 401 || r.status === 403 || /cloudflareaccess\.com|\/cdn-cgi\/access/.test(to) ? 'refused' : 'unknown';
  } catch { return 'unknown'; }
}
