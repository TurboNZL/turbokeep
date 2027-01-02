// Uses the try-out on a running emulator the way a person would, with a throwaway TurboKeep server and made-up notes, and checks on that server that it happened.
//   node native/android/ci/drive.mjs <apk> <folder for the pictures>
import { execFileSync, spawn } from 'node:child_process';
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const [apk, out] = process.argv.slice(2); const APP = 'turbonzl.turbokeep.android.tryout'; const PORT = 47990; mkdirSync(out, { recursive: true });
const adb = (...a) => execFileSync('adb', a, { maxBuffer: 1 << 27 }); const sh = (c) => adb('shell', c).toString(); const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let wrong = 0; const check = (name, ok, more = '') => { if (!ok) wrong++; console.log(ok ? 'CHECK ok   ' : 'CHECK WRONG', name, ok ? '' : more); };
const crashed = () => { const l = adb('logcat', '-d', '-b', 'crash').toString(); if (l.includes(APP)) { console.log(l.split('\n').slice(0, 80).map((x) => `CRASH ${x}`).join('\n')); return true; } return false; };
const shot = (n) => writeFileSync(`${out}/${n}.png`, adb('exec-out', 'screencap', '-p'));
function nodes() { for (let i = 0; i < 4; i++) { try { sh('uiautomator dump /sdcard/ui.xml'); const x = adb('exec-out', 'cat', '/sdcard/ui.xml').toString(); return [...x.matchAll(/<node [^>]*>/g)].map(([n]) => { const g = (k) => (new RegExp(` ${k}="([^"]*)"`).exec(n)?.[1] ?? '').replaceAll('&amp;', '&').replaceAll('&#10;', '\n'); return { t: g('text'), d: g('content-desc'), b: g('bounds').match(/\d+/g)?.map(Number) }; }); } catch { /* the screen was moving */ } } return []; }
// a row's tick box is described by the row's title, so the words on the screen come before a description
const find = (l, all = nodes()) => all.find((n) => n.t === l) ?? all.find((n) => n.d === l) ?? all.find((n) => n.t.startsWith(l)) ?? all.find((n) => n.d.startsWith(l));
async function tap(l, { wait = 1300, tries = 6 } = {}) { for (let i = 0; i < tries; i++) { const n = find(l); if (n?.b) { sh(`input tap ${(n.b[0] + n.b[2]) >> 1} ${(n.b[1] + n.b[3]) >> 1}`); await sleep(wait); return true; } await sleep(900); } shot(`missing-${l.replace(/\W+/g, '-').slice(0, 30)}`); check(`"${l}" is on the screen`, false, nodes().map((n) => n.t || n.d).filter(Boolean).join(' | ').slice(0, 900)); return false; }
const type = async (t) => { for (let i = 0; i < t.length; i += 12) sh(`input text '${t.slice(i, i + 12).replaceAll(' ', '%s')}'`); await sleep(900); };
const back = async () => { sh('input keyevent 4'); await sleep(1300); };
const says = (l) => !!find(l); const soon = async (...all) => { for (let i = 0; i < 8; i++) { const n = nodes(); if (all.every((l) => find(l, n))) return true; await sleep(1200); } return false; };
const swipe = async (l, left, ms = 500) => { const n = find(l); if (!n?.b) return check(`"${l}" to swipe`, false); const y = (n.b[1] + n.b[3]) >> 1; sh(left ? `input swipe 850 ${y} 120 ${y} ${ms}` : `input swipe 200 ${y} 950 ${y} ${ms}`); await sleep(1800); };

const restart = async () => { sh(`am force-stop ${APP}`); sh(`am start -n ${APP}/app.turbokeep.MainActivity`); await sleep(5000); };
// a slow pull, photographed half way: what a swipe shows under the row
const pulling = async (l, name) => { const n = find(l); if (!n?.b) return; const y = (n.b[1] + n.b[3]) >> 1; sh(`input swipe 200 ${y} 950 ${y} 4000 & sleep 2.5; screencap -p /sdcard/mid.png; wait`); writeFileSync(`${out}/${name}.png`, adb('exec-out', 'cat', '/sdcard/mid.png')); await sleep(2000); };

const data = mkdtempSync(join(tmpdir(), 'keep-'));
const server = spawn('node', ['apps/server/dist/server.mjs'], { env: { ...process.env, TURBOKEEP_DATA: data, TURBOKEEP_PORT: String(PORT), HOST: '127.0.0.1', TURBOKEEP_ADMIN_USER: 'sam', TURBOKEEP_ADMIN_PASSWORD: 'a long test password' }, stdio: 'inherit' });
const url = `http://127.0.0.1:${PORT}`; let token = '';
const api = async (method, path, body) => { const r = await fetch(url + path, { method, headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) }, body: body && JSON.stringify(body) }); if (!r.ok) throw new Error(`${method} ${path}: ${r.status} ${await r.text()}`); return r.json(); };
const notes = (q = '') => api('GET', `/api/notes?${q}`); const titled = async (t, q) => (await notes(q)).find((n) => n.title === t);

try {
  for (let i = 0; ; i++) { try { await api('GET', '/api/health'); break; } catch (e) { if (i > 40) throw e; await sleep(500); } }
  token = (await api('POST', '/api/auth/login', { username: 'sam', password: 'a long test password', device: 'CI' })).token;
  const noon = new Date(); noon.setHours(12, 0, 0, 0);
  for (const [title, more] of [['Book the ferry', { dueDate: noon.toISOString() }], ['Water the plants', {}], ['Call the plumber', { tags: ['house'] }], ['Packing', { noteType: 'markdown', text: '## Bags\n\n- [ ] torch\n- [x] tent\n\nSee **the shed** first.' }], ['Old receipt', {}], ['Wifi password', { onList: false, tags: ['house'] }]]) await api('POST', '/api/notes', { title, onList: true, ...more });

  adb('install', '-r', apk); adb('logcat', '-c'); sh('cmd uimode night yes'); sh('settings put secure show_ime_with_hard_keyboard 0'); sh(`pm grant ${APP} android.permission.CAMERA || true`);
  adb('reverse', `tcp:${PORT}`, `tcp:${PORT}`);
  sh(`am start -n ${APP}/app.turbokeep.MainActivity`); await sleep(9000); shot('01-connect'); check('the first screen', await soon('Welcome to TurboKeep', 'Scan the code'));
  const code = `KEEP1-${Buffer.from(JSON.stringify({ u: url, t: token })).toString('base64url')}`;
  sh(`am start -a android.intent.action.VIEW -d 'turbokeep://pair?code=${code}' ${APP}`); await sleep(2500); shot('02-asks'); await tap('Connect', { wait: 2500 });
  const paired = await soon('Home', 'Book the ferry'); check('paired, and the list is there', paired); await sleep(1500); shot('03-home'); if (!paired) throw new Error('not paired: nothing after this can work');

  await tap('Add a task'); await type('Buy stamps'); shot('04-typing'); await tap('Add', { wait: 2000 }); check('a task is added', !!(await titled('Buy stamps', 'list=1'))); shot('04-added');
  // straight after typing, without starting over
  await pulling('Buy stamps', '05-pulling'); check('a pull works right after adding', !!(await titled('Buy stamps', 'view=archived')));
  // the quick flick to the right is only reported: it is not always taken on the emulator (the kit's session has it)
  await swipe('Water the plants', false, 250); if (await titled('Water the plants', 'view=archived')) console.log('NOTE the 250 ms flick was taken'); else { console.log('NOTE the 250 ms flick from x=200 was not taken'); await swipe('Water the plants', false); } shot('05-after'); check('a swipe to the right archives', !!(await titled('Water the plants', 'view=archived'))); shot('05-swiped'); await tap('Undo', { wait: 2000 }); check('and undo brings it back', !!(await titled('Water the plants', 'list=1')));
  await swipe('Old receipt', true); check('a swipe to the left bins it', !!(await titled('Old receipt', 'view=trashed')));

  // the box ticks, the row opens
  { const n = find('Book the ferry'); if (n?.b) { sh(`input tap 95 ${(n.b[1] + n.b[3]) >> 1}`); await sleep(2500); } check('the box ticks a task off', !!(await titled('Book the ferry', 'view=archived')), JSON.stringify(nodes().map((x) => x.t || x.d).filter(Boolean))); shot('05-ticked'); await tap('Undo', { wait: 2000 }); }
  await tap('Packing', { wait: 2000 }); shot('06-written'); check('a Markdown note is read', says('Bags') && says('torch')); await back();
  await tap('Call the plumber', { wait: 2000 }); shot('07-note'); await tap('Note'); await type('Tuesday morning'); await sleep(2500); check('what is typed is saved', (await titled('Call the plumber', 'list=1'))?.text === 'Tuesday morning', JSON.stringify((await titled('Call the plumber', 'list=1'))?.text)); await back(); await back();
  check('back at the list', await soon('Book the ferry'));

  await tap('Tags'); await sleep(900); shot('08-tags'); check('the tags are in a sheet', says('house')); await back();
  await tap('Archive', { wait: 1800 }); shot('09-archive'); await tap('Bin', { wait: 1800 }); shot('10-bin'); check('the bin holds it', says('Old receipt'));
  await tap('Settings', { wait: 1800 }); shot('11-settings'); check('settings stand in the dock', says('Appearance'));
  await tap('Home', { wait: 1500 }); sh('cmd uimode night no'); await sleep(2500); shot('12-light'); sh('cmd uimode night yes'); await sleep(1500);
  sh(`am force-stop ${APP}`); sh(`am start -n ${APP}/app.turbokeep.MainActivity`); await sleep(5000); shot('13-restarted'); check('still signed in after a restart, with the list', await soon('Book the ferry'));
} catch (e) { console.log(e.stack); wrong++; shot('stopped'); } finally { if (crashed()) wrong++; server.kill(); }
console.log(wrong ? `${wrong} wrong` : 'all right'); process.exit(wrong ? 1 : 0);
