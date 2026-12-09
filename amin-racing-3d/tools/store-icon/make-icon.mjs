// Renders the game's adaptive launcher icon (res/drawable/ic_launcher_*.xml) to a 512x512 PNG for
// store listings (Myket). usage: npm i @resvg/resvg-js && node make-icon.mjs <out.png> [size]
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { Resvg } from '@resvg/resvg-js';

const here = dirname(fileURLToPath(import.meta.url));
const res = join(here, '..', '..', 'app', 'src', 'main', 'res', 'drawable');
const color = (c) => {               // #AARRGGBB / #RRGGBB -> fill + opacity
  c = c.replace('#', '');
  if (c.length === 6) return { fill: '#' + c, op: 1 };
  return { fill: '#' + c.slice(2), op: parseInt(c.slice(0, 2), 16) / 255 };
};
let gid = 0;
function convert(xml) {
  let out = '';
  // gradients written as <aapt:attr> children of a path
  xml = xml.replace(/<path([^>]*?)>\s*<aapt:attr[^>]*>\s*<gradient([^>]*?)\/>\s*<\/aapt:attr>\s*<\/path>/g, (m, p, g) => {
    const a = (s, k) => (s.match(new RegExp('android:' + k + '="([^"]*)"')) || [])[1];
    const id = 'g' + (gid++);
    const s = color(a(g, 'startColor')), e = color(a(g, 'endColor'));
    out += `<defs><linearGradient id="${id}" gradientUnits="userSpaceOnUse" x1="${a(g, 'startX')}" y1="${a(g, 'startY')}" x2="${a(g, 'endX')}" y2="${a(g, 'endY')}">` +
      `<stop offset="0" stop-color="${s.fill}" stop-opacity="${s.op}"/><stop offset="1" stop-color="${e.fill}" stop-opacity="${e.op}"/></linearGradient></defs>`;
    return `<path android:fillColor="url(#${id})"${p}/>`;
  });
  const body = xml
    .replace(/<\?xml[^>]*>/, '').replace(/<!--[\s\S]*?-->/g, '')
    .replace(/<vector[^>]*>/, '').replace(/<\/vector>/, '')
    .replace(/<group([^>]*)>/g, (m, g) => {
      const tx = (g.match(/translateX="([^"]*)"/) || [, 0])[1], ty = (g.match(/translateY="([^"]*)"/) || [, 0])[1];
      return `<g transform="translate(${tx} ${ty})">`;
    }).replace(/<\/group>/g, '</g>')
    .replace(/<path([^>]*?)\/>/g, (m, p) => {
      const fc = (p.match(/android:fillColor="([^"]*)"/) || [])[1];
      const d = (p.match(/android:pathData="([^"]*)"/) || [])[1];
      if (fc.startsWith('url(')) return `<path d="${d}" fill="${fc}"/>`;
      const c = color(fc);
      return `<path d="${d}" fill="${c.fill}" fill-opacity="${c.op.toFixed(3)}"/>`;
    });
  return out + body;
}
const out = process.argv[2] || 'icon-512.png';
const size = Number(process.argv[3] || 512);
// the launcher shows the centre of the 108x108 canvas; keep a little more so the 3D badge fits
const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="11 9 86 86" width="${size}" height="${size}">` +
  convert(readFileSync(join(res, 'ic_launcher_background.xml'), 'utf8')) +
  convert(readFileSync(join(res, 'ic_launcher_foreground.xml'), 'utf8')) + '</svg>';
writeFileSync(out, new Resvg(svg, { fitTo: { mode: 'width', value: size } }).render().asPng());
console.log('wrote', out);
