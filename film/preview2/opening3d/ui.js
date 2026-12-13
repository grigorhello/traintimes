// The Schedule screen redrawn as vectors on a 2D canvas (the flat display of the slab), from measurements of the real
// simulator screenshot (1320 x 2868). The list is its own tall canvas so it can scroll; the header comes from the real screen.
import * as E from './engine.js';
import { typeset, shift, scaleAbout, place, circlePath, rrPath } from './type.js';
const { THREE } = E;

export const SW = 1320, SH = 2868, K = 2, LY0 = 560, LY1 = 3200, HEAD_H = 880;
const PXMIN = 634 / 30;                       // list px per minute
export const cardTop = i => 1006 + 634 * i;   // list y of card i's top edge (card 0 = 4:43 PM)
export const CARD_X0 = 247, CARD_X1 = 1259, CARD_H = 353;
const COL = { ground: '#F6F7FB', rail: 'rgb(226,230,238)', slate: 'rgb(94,110,133)', label: 'rgb(71,85,105)', ink: 'rgb(17,24,39)', green: 'rgb(12,123,83)', bolt: 'rgb(124,138,160)', dash: 'rgb(231,233,236)' };
export const TRAINS = [
  { time: '4:43 PM', arr: '5:13 PM', ride: '30 min ride', boarding: true, platform: '7/8' },
  { time: '5:13 PM', arr: '5:43 PM', ride: '30 min ride' },
  { time: '5:43 PM', arr: '6:13 PM', ride: '30 min ride' },
  { time: '6:13 PM', arr: '6:43 PM', ride: '30 min ride' },
  { time: '6:43 PM', arr: '7:13 PM', ride: '30 min ride' },
];

let icons = null;
export function setIcons(ic) { icons = ic; }
const P = cmds => E.path2D(cmds.commands ? cmds : { commands: cmds });
const fill = (ctx, pth, col, alpha = 1) => { ctx.save(); ctx.globalAlpha *= alpha; ctx.fillStyle = col; ctx.fill(pth instanceof Path2D ? pth : P(pth), 'nonzero'); ctx.restore(); };
const timeOrigin = () => 306 - typeset('db', '10:17 PM', 100, 0.66).x1;

function drawCard(ctx, i, tr, st) {
  const T = cardTop(i), dy = T - 1006;
  // card with the app's soft shadow
  ctx.save(); ctx.shadowColor = 'rgba(30,40,70,0.11)'; ctx.shadowBlur = 18 * K; ctx.shadowOffsetY = 5 * K; fill(ctx, rrPath(CARD_X0, T, CARD_X1, T + CARD_H, 50), '#FFFFFF'); ctx.restore();
  const time = place('db', tr.time, 100, { o: timeOrigin() }, T + 134.5, 0.66); fill(ctx, time, COL.ink);
  fill(ctx, E.svgCommands(icons.boltslash.d, time.x2 + 39 - 784.4, dy), COL.bolt);
  // bell: outline, or filled green once this train is in My trains
  const on = i === 1 ? (st.bellOn || 0) : 0, sc = i === 1 ? (st.bellScale ?? 1) : 1, bcx = 1188, bcy = T + 98.5;
  if (on < 1) fill(ctx, scaleAbout(E.svgCommands(icons.bell.d, 0, dy).commands, sc, bcx, bcy), COL.label, 1 - on);
  if (on > 0) fill(ctx, scaleAbout(E.svgCommands(icons.bellfill.d, 0, T - 1636).commands, sc, bcx, bcy), COL.green, on);
  fill(ctx, place('r', 'Platform', 43.6, { l: 298 }, T + 213.5), COL.label);
  if (tr.platform) {
    fill(ctx, rrPath(494, T + 164, 610, T + 231, 17), COL.green); fill(ctx, place('b', tr.platform, 40, { c: 552 }, T + 212, 0.62), '#FFFFFF');
    fill(ctx, circlePath(634, T + 200.5, 3.2), COL.label);
    fill(ctx, place('s', 'in ' + (st.mins || '5') + ' min', 44, { l: 661 }, T + 213.5, 0.68), COL.ink);
  } else {
    fill(ctx, rrPath(494, T + 164, 596, T + 231, 17), COL.dash); fill(ctx, rrPath(524, T + 194.5, 566, T + 200.5, 3), COL.slate);
  }
  fill(ctx, place('r', tr.ride, 38.3, { r: 1227 }, T + 211.5, 0.65), COL.label);
  if (tr.boarding) {
    const pr = st.halo ?? 0.44; fill(ctx, circlePath(308, T + 275.5, 14 + 21 * pr), COL.green, 0.6 * (1 - pr));
    fill(ctx, circlePath(308, T + 275.5, 14), COL.green); fill(ctx, place('s', 'Boarding', 47, { l: 338 }, T + 294.5), COL.green);
  } else {
    ctx.save(); ctx.strokeStyle = COL.label; ctx.lineWidth = 6; ctx.beginPath(); ctx.arc(308.5, T + 275.5, 12, 0, Math.PI * 2); ctx.stroke(); ctx.restore();
    fill(ctx, place('s', 'Scheduled', 47, { l: 350 }, T + 292.5), COL.label);
  }
  const arr = place('db', tr.arr, 51, { r: 1225 }, T + 294.5, 0.66); fill(ctx, arr, COL.ink);
  fill(ctx, place('r', 'Arrival', 38, { r: arr.x1 - 23 }, T + 294.5), COL.label);
}

// st: { bellOn 0..1, bellScale, mins, halo 0..1 }
export function drawList(ctx, st = {}) {
  ctx.setTransform(K, 0, 0, K, 0, -LY0 * K);
  ctx.fillStyle = COL.ground; ctx.fillRect(0, LY0, SW, LY1 - LY0);
  ctx.fillStyle = COL.rail; ctx.fillRect(183, LY0, 6, LY1 - LY0);
  // quarter-hour gridlines and their labels (4:43 PM is minute 0)
  const y0 = cardTop(0) + 98.5;
  for (let m = -28; m < 200; m += 15) {
    const y = y0 + m * PXMIN; if (y < LY0 - 40 || y > LY1 + 40) continue;
    ctx.fillStyle = COL.rail; ctx.fillRect(183, y - 1.5, 1259 - 183 + 1, 3);
    const tot = 16 * 60 + 43 + m, hh = Math.floor(tot / 60) % 12 || 12, mm = String(tot % 60).padStart(2, '0');
    fill(ctx, place('r', hh + ':' + mm, 38.5, { r: 152.5 }, y + 14, 0.62), COL.label);
  }
  // Now: 5.9 minutes before the 4:43
  const yn = y0 - 5.9 * PXMIN; ctx.fillStyle = COL.green; ctx.fillRect(171, yn - 3, 1259 - 171 + 1, 6);
  fill(ctx, circlePath(185.5, yn, 14.5), COL.green); fill(ctx, place('s', 'Now', 38.5, { r: 154 }, yn + 13.5), COL.green);
  TRAINS.forEach((tr, i) => {
    const y = cardTop(i) + 98.5;
    ctx.fillStyle = COL.slate; ctx.fillRect(198, y - 3, 50, 6);
    ctx.save(); ctx.fillStyle = 'rgb(253,253,254)'; ctx.strokeStyle = COL.slate; ctx.lineWidth = 6; ctx.beginPath(); ctx.arc(185.5, y, 14.7, 0, Math.PI * 2); ctx.fill(); ctx.stroke(); ctx.restore();
    drawCard(ctx, i, tr, st);
  });
}

// The header (line name, route card, day strip) as the real screen shows it, without the system status bar
// and without the early-stage Feedback pill; fades out at its lower edge like the app's inset.
export async function makeHeader(src = 's1.png') {
  const img = new Image(); img.src = src; await img.decode();
  const cv = document.createElement('canvas'); cv.width = SW; cv.height = HEAD_H; const ctx = cv.getContext('2d');
  ctx.drawImage(img, 0, 0);
  ctx.fillStyle = COL.ground; ctx.fillRect(0, 0, SW, 196); ctx.fillRect(900, 196, 420, 140);
  // the film's route ends at Clarkson: the destination row redrawn in place (white row, same ink, same size)
  ctx.fillStyle = '#FFFFFF'; ctx.fillRect(198, 536, 330, 60); fill(ctx, place('m', 'Clarkson GO', 49.8, { l: 207 }, 583.5, 0), COL.ink);
  const g = ctx.createLinearGradient(0, 832, 0, 868); g.addColorStop(0, 'rgba(0,0,0,1)'); g.addColorStop(1, 'rgba(0,0,0,0)');
  ctx.globalCompositeOperation = 'destination-in'; ctx.fillStyle = g; ctx.fillRect(0, 0, SW, HEAD_H); ctx.globalCompositeOperation = 'source-over';
  return cv;
}

export function makeUI(headerCanvas) {
  const list = document.createElement('canvas'); list.width = SW * K; list.height = (LY1 - LY0) * K;
  const ctx = list.getContext('2d');
  const mk = (cv, mip) => { const t = new THREE.CanvasTexture(cv); t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = E.maxAniso; t.generateMipmaps = mip; t.minFilter = mip ? THREE.LinearMipmapLinearFilter : THREE.LinearFilter; t.magFilter = THREE.LinearFilter; t.wrapS = t.wrapT = THREE.ClampToEdgeWrapping; return t; };
  const tList = mk(list, true), tHead = mk(headerCanvas, true); tHead.premultiplyAlpha = true;
  // a quarter-size copy blurred by 13 screenshot px: what frosted glass shows of the list beneath it
  const soft = document.createElement('canvas'); soft.width = SW * K / 4; soft.height = (LY1 - LY0) * K / 4; const sctx = soft.getContext('2d');
  const tSoft = mk(soft, false);
  let key = null;
  const uniforms = { uList: { value: tList }, uSoft: { value: tSoft }, uHead: { value: tHead }, uScroll: { value: 0 } };
  return { uniforms, tList, tHead, set(st) { const k = JSON.stringify(st); if (k === key) return false; key = k; drawList(ctx, st); tList.needsUpdate = true;
    sctx.fillStyle = COL.ground; sctx.fillRect(0, 0, soft.width, soft.height); sctx.filter = 'blur(' + (13 * K / 4) + 'px)'; sctx.drawImage(list, 0, 0, soft.width, soft.height); sctx.filter = 'none'; tSoft.needsUpdate = true; return true; } };
}

// GLSL: the lit display colour at a point of the screen plane (world xz), shared by the screen and by the glass over it.
export const UI_GLSL = `
uniform sampler2D uList, uHead; uniform float uScroll;
vec3 uiTex(vec2 w, float bias){
  vec2 s = w * 100.0 + vec2(660.0, 1434.0);
  float ly = s.y + uScroll;
  vec3 c = texture2D(uList, vec2(s.x / ${SW}.0, 1.0 - (ly - ${LY0}.0) / ${LY1 - LY0}.0), bias).rgb;
  if (s.y < ${HEAD_H}.0) { vec4 h = texture2D(uHead, vec2(s.x / ${SW}.0, 1.0 - s.y / ${HEAD_H}.0), bias); c = c * (1.0 - h.a) + h.rgb; }
  return c * 0.955;
}
uniform sampler2D uSoft;
vec3 uiSoft(vec2 w){
  vec2 s = w * 100.0 + vec2(660.0, 1434.0);
  return texture2D(uSoft, vec2(s.x / ${SW}.0, 1.0 - (s.y + uScroll - ${LY0}.0) / ${LY1 - LY0}.0)).rgb * 0.955;
}`;

// GLSL: radiance of the painted studio in a world direction (the same soft boxes as the PMREM environment).
export const ENV_GLSL = `
float sst_(float a, float b, float x){ float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float envBox_(float az, float el, float A, float EL, float WW, float HH, float F){ float da = abs(mod(az - A + 540.0, 360.0) - 180.0), de = abs(el - EL);
  return (1.0 - sst_(WW * 0.5 - F * 0.5, WW * 0.5 + F * 0.5, da)) * (1.0 - sst_(HH * 0.5 - F * 0.5, HH * 0.5 + F * 0.5, de)); }
float envL(vec3 d, float soft){
  float el = degrees(asin(clamp(d.y, -1.0, 1.0))), az = degrees(atan(d.x, -d.z));
  float L = 0.45 + 0.17 * sst_(-6.0, 6.0, el);
  L = mix(L, 1.6, envBox_(az, el, 45.0, 60.0, 60.0, 36.0, 8.0 * soft));
  L = mix(L, 2.2, envBox_(az, el, 0.0, 43.0, 110.0, 10.0, 4.0 * soft));
  L = mix(L, 0.18, envBox_(az, el, 0.0, 58.0, 40.0, 20.0, 6.0 * soft));
  L = mix(L, 0.90, envBox_(az, el, -150.0, 35.0, 90.0, 50.0, 15.0 * soft));
  L = mix(L, 0.25, envBox_(az, el, 95.0, 14.0, 50.0, 28.0, 6.0 * soft));
  return L;
}`;
