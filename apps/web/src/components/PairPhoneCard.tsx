import { useEffect, useState } from 'react';
import { Copy, Smartphone } from 'lucide-react';
import qrcode from 'qrcode-generator';
import { api, ApiError } from '../lib/api.ts';
import { copyText } from '../lib/clip.ts';
import { useStore } from '../lib/store.ts';
import { serverBase } from '../lib/native.ts';
import { createPairCodec } from '../lib/pairCode.ts';
import { Section } from './Section.tsx';

/** TurboKeep's pairing codes start with KEEP1-, so one made for another TurboNZL app is never taken for this one's. */
export const keepCodec = createPairCodec('KEEP1-');

/** The code as a picture the phone's camera opens the app with. Always dark on white: that is what cameras read. */
function Qr({ code }: { code: string }) {
  const q = qrcode(0, 'L');
  q.addData(`turbokeep://pair?code=${code}`); q.make();
  const n = q.getModuleCount();
  let d = '';
  for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) if (q.isDark(y, x)) d += `M${x} ${y}h1v1h-1z`;
  return <svg viewBox={`-4 -4 ${n + 8} ${n + 8}`} role="img" aria-label="Pairing code as a QR code" shapeRendering="crispEdges" className="w-full max-w-[19rem] rounded-theme bg-white"><path d={d} fill="#000" /></svg>;
}

/**
 * Settings > This app: sets up the Android app from a QR code or one paste. The server makes the code (apps/server/src/pair.ts): its address, a token of its own
 * ("Paired device", revocable in Account > API tokens) and, behind Cloudflare Access, the service token saved here, tried before the code is shown.
 */
export function PairPhoneCard() {
  const { settings, updateSettings } = useStore();
  const [address, setAddress] = useState(serverBase() || location.origin);
  const [access, setAccess] = useState<{ id: string; saved: boolean; behindAccess: boolean } | null>(null);
  const [asking, setAsking] = useState(false);
  // a token typed into this browser before the server kept it is offered, not lost
  const [id, setId] = useState(settings.cfAccessId);
  const [secret, setSecret] = useState(settings.cfAccessSecret);
  const [made, setMade] = useState<{ code: string; access: boolean; check: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [note, setNote] = useState('');
  const load = () => api.access().then((a) => { setAccess(a); if (a.id) setId(a.id); if (a.behindAccess && !a.saved) setAsking(true); }, () => {});
  useEffect(() => { void load(); }, []);

  const run = async (f: () => Promise<void>) => {
    setBusy(true); setError(''); setNote('');
    try { await f(); } catch (e) { setError((e as Error).message); if (e instanceof ApiError && e.body?.needsAccess) setAsking(true); } finally { setBusy(false); }
  };
  const make = () => run(async () => { setMade(null); setMade(await api.pair(address)); });
  const save = (i: string, s: string) => run(async () => {
    await api.saveAccess(i, s);
    updateSettings({ cfAccessId: '', cfAccessSecret: '' }); // it lives on the server now
    setSecret(''); setMade(null); setNote(i ? 'Saved. Now make a code.' : 'Removed.'); if (!i) setId('');
    await load();
  });

  return (
    <Section title="Pair a phone">
      <p className="text-sm text-muted">Sets up the TurboKeep Android app in one go: press Scan the code on the app's first screen and point the phone at the picture, or paste the code there.</p>
      <label className="block space-y-1 text-sm">Address the phone should use<input className="input" value={address} placeholder="https://keep.example.com" onChange={(e) => { setAddress(e.target.value); setMade(null); }} /></label>
      <p className="text-xs text-muted">Use one that works from where the phone will be: the tunnel address for mobile data, not a home-network one.</p>
      <details className="rounded-theme border border-line p-3 text-sm" open={asking} onToggle={(e) => setAsking(e.currentTarget.open)}>
        <summary className="cursor-pointer">Cloudflare Access service token {access?.saved ? '(saved)' : access?.behindAccess ? <span className="font-medium text-warn">(needed: you came here through Cloudflare Access)</span> : '(only if the server is behind Cloudflare Access)'}</summary>
        <form className="mt-3 space-y-2" onSubmit={(e) => { e.preventDefault(); void save(id.trim(), secret.trim()); }}>
          <p className="text-xs text-muted">Zero Trust &gt; Access &gt; Service credentials. It also needs a policy with the action <em>Service Auth</em> on this application. It is kept on your TurboKeep server and goes into every code you make.</p>
          <label className="block space-y-1">Client ID<input className="input font-mono" autoComplete="off" placeholder="xxxxxxxx.access" value={id} onChange={(e) => setId(e.target.value)} /></label>
          <label className="block space-y-1">Client secret<input className="input font-mono" type="password" autoComplete="off" placeholder={access?.saved ? 'Saved. Type a new one to replace it' : 'Shown once when the token is made'} value={secret} onChange={(e) => setSecret(e.target.value)} /></label>
          <div className="flex gap-2"><button className="btn" disabled={busy || !id.trim() || !secret.trim()}>Save</button>{access?.saved && <button type="button" className="btn btn-ghost" disabled={busy} onClick={() => void save('', '')}>Remove</button>}</div>
        </form>
      </details>
      <button type="button" className="btn btn-accent" disabled={busy || !address.trim()} onClick={() => void make()}><Smartphone size={15} />{busy ? 'Checking…' : 'Make a code'}</button>
      {error && <p role="alert" className="text-sm text-bad">{error}</p>}
      {note && <p role="status" className="text-sm text-muted">{note}</p>}
      {made && (
        <div className="space-y-3 text-sm">
          <p role="status">{made.check === 'ok' ? `Checked: the address answers${made.access ? ' and Cloudflare Access lets the service token through' : ''}.` : 'The server could not try this address itself. If the phone cannot connect, check the address first.'}</p>
          <Qr code={made.code} />
          <textarea readOnly className="input font-mono text-xs" rows={4} aria-label="Pairing code" value={made.code} onFocus={(e) => e.currentTarget.select()} />
          <button type="button" className="btn" onClick={() => void copyText(made.code).then((ok) => setNote(ok ? 'Code copied.' : 'Could not copy: select it by hand.'))}><Copy size={15} />Copy code</button>
          <p className="text-xs text-warn">Whoever has this code can read and change your notes{made.access ? ' and pass your Cloudflare Access' : ''}. Only send it to yourself. If it leaks, revoke “Paired device” in Account &gt; API tokens{made.access ? ' and rotate the service token' : ''}.</p>
        </div>)}
    </Section>
  );
}
