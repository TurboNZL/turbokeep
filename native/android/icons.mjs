#!/usr/bin/env node
// Writes the icons on the core's list (../screens.json, and the ones every app has) as Android drawables, and the table the painter looks them up in.
// lucide's (ISC licence). From TurboPantry's script.
//   node native/android/icons.mjs <a folder with lucide-react 1.x in node_modules>
import { mkdirSync, readFileSync, writeFileSync, copyFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const lucide = join(resolve(process.argv[2] ?? '.'), 'node_modules/lucide-react');
const main = join(here, 'app/src/main');
const kebab = (s) => s.replace(/([A-Z])/g, '-$1').replace(/(\d+)/g, '-$1').replace(/^-/, '').toLowerCase();
const listed = [...new Set(['Plus', 'Trash2', 'Check', ...JSON.parse(readFileSync(join(here, '../screens.json'), 'utf8')).icons])];

const n = (v) => Number(v ?? 0);
const paths = {
  path: (a) => a.d,
  circle: ({ cx, cy, r }) => `M${n(cx) - n(r)},${cy}a${r},${r} 0 1,0 ${2 * n(r)},0a${r},${r} 0 1,0 ${-2 * n(r)},0z`,
  line: ({ x1, y1, x2, y2 }) => `M${x1},${y1}L${x2},${y2}`,
  polyline: ({ points }) => { const p = points.trim().split(/[\s,]+/); return 'M' + p.map((v, i) => v + (i % 2 ? (i < p.length - 1 ? 'L' : '') : ',')).join(''); },
  rect: ({ x, y, width: w, height: h, rx }) => { const r = n(rx); return `M${n(x) + r},${n(y)}h${w - 2 * r}a${r},${r} 0 0,1 ${r},${r}v${h - 2 * r}a${r},${r} 0 0,1 ${-r},${r}h${-(w - 2 * r)}a${r},${r} 0 0,1 ${-r},${-r}v${-(h - 2 * r)}a${r},${r} 0 0,1 ${r},${-r}z`; },
};
mkdirSync(join(main, 'res/drawable'), { recursive: true });
const read = (file) => { const t = readFileSync(join(lucide, `dist/esm/icons/${file}.mjs`), 'utf8'); const to = /\{ default \} from '\.\/(.+)\.mjs'/.exec(t); return to ? read(to[1]) : t; }; // an old name leads to the new one
const drawable = (name) => `ic_l_${kebab(name).replaceAll('-', '_')}`;
for (const name of listed) {
  const { node: nodes } = new Function(`return ${/const __iconData = (\{[\s\S]*?\n\});/.exec(read(kebab(name)))[1]}`)();
  const body = nodes.map(([tag, a]) => `    <path android:pathData="${paths[tag](a)}" android:strokeColor="#FF000000" android:strokeWidth="2" android:strokeLineCap="round" android:strokeLineJoin="round" />`).join('\n');
  writeFileSync(join(main, `res/drawable/${drawable(name)}.xml`), `<!-- lucide "${kebab(name)}" (ISC), made by native/android/icons.mjs -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n${body}\n</vector>\n`);
}
const lower = (s) => s[0].toLowerCase() + s.slice(1);
writeFileSync(join(main, 'kotlin/app/turbokeep/Icons.kt'), `// Made by native/android/icons.mjs from native/screens.json. Do not edit.\npackage app.turbokeep\n\n/** The picture for each icon the core can name. */\nval ICONS: Map<String, Int> = mapOf(\n${listed.map((x) => `    "${lower(x)}" to R.drawable.${drawable(x)},`).join('\n')}\n)\n`);
copyFileSync(join(lucide, 'LICENSE'), join(main, 'assets/Lucide-LICENSE.txt'));
console.log(`${listed.length} icons`);
