// One-feature cuts: ?opt=A (the platform lands), B (it knows your stop), C (a delay finds you).
import * as K from './common.js';
const { E } = K;
const QS = new URLSearchParams(location.search);
const opt = (QS.get('opt') || 'A').toUpperCase();
const M = await import('./opt' + opt + '.js');
window.renderFrame = (i, o = {}) => {
  M.setSample?.(null);
  const t = i / K.FPS, st0 = M.stateAt(t), N = o.N || st0.N;
  const cap = M.drawCaptions(t) && !o.noCaption;
  // ?mix=1: each lens sample gets a shuffled moment of the shutter. In order, the moments and the lens positions fall on
  // a lattice, which shows as fine hatching on something that moves fast while out of focus (the falling chip).
  let order = null;
  if (QS.get('mix')) { order = [...Array(N).keys()]; let s = (i * 2654435761 + 12345) >>> 0; const rnd = () => (s = (s * 1664525 + 1013904223) >>> 0) / 4294967296;
    for (let a = N - 1; a > 0; a--) { const b = Math.floor(rnd() * (a + 1)); [order[a], order[b]] = [order[b], order[a]]; } }
  const at = (k) => { for (const g of K.GLASS) g.uniforms.uSample.value = k + i * 7; if (!(st0.blur && !o.noBlur)) return st0; M.setSample?.(k); const st = M.stateAt(t + (((order ? order[k] : k) + 0.5) / N - 0.5) / 60); M.setSample?.(null); return st; };
  const t0 = performance.now(); E.renderAccum(at, N, { seed: i, caption: cap, vignette: st0.vignette });
  return { ms: performance.now() - t0, N };
};
window.png = () => document.getElementById('c').toDataURL('image/png');
window.where = (i) => { const st = M.stateAt(i / K.FPS), o = {}; for (const [k, v] of Object.entries(M.anchors || {})) o[k] = E.project(st.pose, v).map(n => +n.toFixed(1)).concat(+E.cocOf(st.pose, v).toFixed(1)); return o; };
// exact projections of world points at a time in frames (may be fractional): for the 2D landing step
window.proj = (i, pts) => { const st = M.stateAt(i / K.FPS); return pts.map(v => E.project(st.pose, v)); };
window.frames = Math.round(M.DURATION * K.FPS);
window.ready = true;
