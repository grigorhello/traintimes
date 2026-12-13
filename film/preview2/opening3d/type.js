// Typesetting helpers shared by the 3D prints and the 2D UI canvas. All positions are screenshot px (1320 x 2868).
import * as E from './engine.js';
const { opentype } = E;
// tabular digits like the app's SF figures: each digit centred in a fixed cell; `track` adds letter spacing in em
export function typeset(fk, str, size, cell = 0.66, track = 0) {
  const font = E.fonts[fk]; let x = 0, prev = null; const cmds = [];
  for (const ch of str) {
    const g = font.charToGlyph(ch); let adv = g.advanceWidth / font.unitsPerEm * size, gx = x;
    if (/[0-9]/.test(ch) && cell) { const a = cell * size; gx = x + (a - adv) / 2; adv = a; }
    else if (prev && !(cell && /[0-9]/.test(prev.ch))) { x += font.getKerningValue(prev.g, g) / font.unitsPerEm * size; gx = x; }
    for (const c of g.getPath(gx, 0, size).commands) cmds.push(c);
    x += adv + track * size; prev = { ch, g };
  }
  const pth = new opentype.Path(); pth.commands = cmds; const bb = pth.getBoundingBox();
  return { cmds, adv: x - track * size, x1: bb.x1, x2: bb.x2 };
}
export function shift(cmds, dx, dy) { return cmds.map(c => { const o = { type: c.type }; for (const k of ['x', 'x1', 'x2']) if (c[k] !== undefined) o[k] = c[k] + dx; for (const k of ['y', 'y1', 'y2']) if (c[k] !== undefined) o[k] = c[k] + dy; return o; }); }
export function scaleAbout(cmds, k, cx, cy) { return cmds.map(c => { const o = { type: c.type }; for (const q of ['x', 'x1', 'x2']) if (c[q] !== undefined) o[q] = cx + (c[q] - cx) * k; for (const q of ['y', 'y1', 'y2']) if (c[q] !== undefined) o[q] = cy + (c[q] - cy) * k; return o; }); }
// where: {o: pen origin} | {l: inkLeft} | {r: inkRight} | {c: inkCentre}; baseline y
export function place(fk, str, size, where, base, cell, track) {
  const t = typeset(fk, str, size, cell, track);
  const dx = where.o !== undefined ? where.o : where.l !== undefined ? where.l - t.x1 : where.r !== undefined ? where.r - t.x2 : where.c - (t.x1 + t.x2) / 2;
  return { commands: shift(t.cmds, dx, base), x1: t.x1 + dx, x2: t.x2 + dx, ox: dx, base, size };
}
export const circlePath = (cx, cy, r) => { const k = 0.5522847 * r; return { commands: [{ type: 'M', x: cx + r, y: cy }, { type: 'C', x1: cx + r, y1: cy + k, x2: cx + k, y2: cy + r, x: cx, y: cy + r }, { type: 'C', x1: cx - k, y1: cy + r, x2: cx - r, y2: cy + k, x: cx - r, y: cy }, { type: 'C', x1: cx - r, y1: cy - k, x2: cx - k, y2: cy - r, x: cx, y: cy - r }, { type: 'C', x1: cx + k, y1: cy - r, x2: cx + r, y2: cy - k, x: cx + r, y: cy }, { type: 'Z' }] }; };
export const rrPath = (x0, y0, x1, y1, r) => { const k = 0.5522847 * r; return { commands: [{ type: 'M', x: x0 + r, y: y0 }, { type: 'L', x: x1 - r, y: y0 }, { type: 'C', x1: x1 - r + k, y1: y0, x2: x1, y2: y0 + r - k, x: x1, y: y0 + r }, { type: 'L', x: x1, y: y1 - r }, { type: 'C', x1: x1, y1: y1 - r + k, x2: x1 - r + k, y2: y1, x: x1 - r, y: y1 }, { type: 'L', x: x0 + r, y: y1 }, { type: 'C', x1: x0 + r - k, y1: y1, x2: x0, y2: y1 - r + k, x: x0, y: y1 - r }, { type: 'L', x: x0, y: y0 + r }, { type: 'C', x1: x0, y1: y0 + r - k, x2: x0 + r - k, y2: y0, x: x0 + r, y: y0 }, { type: 'Z' }] }; };
