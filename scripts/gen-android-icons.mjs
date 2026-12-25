#!/usr/bin/env node
// Writes the icons the web client uses (lucide, ISC licence) as Android drawables, so that both show the same ones: res/drawable/ic_l_<name>.xml.
// Usage: node scripts/gen-android-icons.mjs
import { mkdirSync, readFileSync, writeFileSync, copyFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const lucide = join(root, 'apps/web/node_modules/lucide-react');
const main = join(root, 'apps/android/app/src/main');
const names = ['pencil', 'pin', 'pin-off', 'tags', 'list-checks', 'download', 'archive', 'archive-restore', 'circle-check', 'rotate-ccw', 'link-2', 'trash-2', 'undo-2', 'arrow-up', 'arrow-down', 'arrow-up-down', 'chevron-down', 'house', 'settings', 'calendar-clock', 'ellipsis', 'arrow-left', 'check'];

const n = (v) => Number(v ?? 0);
const paths = {
  path: (a) => a.d,
  circle: ({ cx, cy, r }) => `M${n(cx) - n(r)},${cy}a${r},${r} 0 1,0 ${2 * n(r)},0a${r},${r} 0 1,0 ${-2 * n(r)},0z`,
  line: ({ x1, y1, x2, y2 }) => `M${x1},${y1}L${x2},${y2}`,
  polyline: ({ points }) => 'M' + points.trim().split(/\s+/).join('L'),
  rect: ({ x, y, width: w, height: h, rx }) => { const r = n(rx); return `M${n(x) + r},${n(y)}h${w - 2 * r}a${r},${r} 0 0,1 ${r},${r}v${h - 2 * r}a${r},${r} 0 0,1 ${-r},${r}h${-(w - 2 * r)}a${r},${r} 0 0,1 ${-r},${-r}v${-(h - 2 * r)}a${r},${r} 0 0,1 ${r},${-r}z`; },
};
mkdirSync(join(main, 'res/drawable'), { recursive: true });
for (const name of names) {
  const src = readFileSync(join(lucide, `dist/esm/icons/${name}.js`), 'utf8');
  const nodes = new Function(`return ${/createLucideIcon\("[^"]+", (\[[\s\S]*\])\);/.exec(src)[1]}`)();
  const body = nodes.map(([tag, a]) => `    <path android:pathData="${paths[tag](a)}" android:strokeColor="#FF000000" android:strokeWidth="2" android:strokeLineCap="round" android:strokeLineJoin="round" />`).join('\n');
  writeFileSync(join(main, `res/drawable/ic_l_${name.replaceAll('-', '_')}.xml`), `<!-- lucide "${name}" (ISC), made by scripts/gen-android-icons.mjs -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n${body}\n</vector>\n`);
}
copyFileSync(join(lucide, 'LICENSE'), join(main, 'assets/Lucide-LICENSE.txt'));
console.log(`${names.length} icons`);
