// Shared pieces of the one-feature cuts: materials, baked contact shadows, the stage, the slab, glass, captions.
// (The look and the helpers are the 20 s film's; see film.js there.)
import * as E from './engine.js';
import { typeset, shift, scaleAbout, place, circlePath, rrPath } from './type.js';
import * as U from './ui.js';
export { E, U, typeset, shift, scaleAbout, place, circlePath, rrPath };
const { THREE, X, Z, W, H } = E;
export { THREE, X, Z, W, H };

await E.loadFonts();
export const icons = await (await fetch('icons.json')).json();
export const ENV = E.makeEnv(E.BOXES);
E.renderer.localClippingEnabled = true;
U.setIcons(icons);

export const C = { ink: '#161D2B', grey: '#5D6676', green: '#0C7B53', mint: '#D5EEE2', bell: '#475569', bolt: '#7C8AA0', white: '#F7F9F8' };
// printed ink: lit and in real focus, with only a trace of sheen so UI colours stay true under the strip light
export const print = (c, o = {}) => new THREE.MeshPhysicalMaterial(Object.assign({ color: c, roughness: 0.35, envMapIntensity: 0.6, specularIntensity: 0.1 }, o));
export const fadePrint = (c, o) => { const m = print(c, o); m.transparent = true; m.depthWrite = false; return m; };
export const MAT = {
  tile: new THREE.MeshPhysicalMaterial({ color: '#F4F5F7', roughness: 0.5, clearcoat: 0.35, clearcoatRoughness: 0.25, vertexColors: true }),
  slab: new THREE.MeshPhysicalMaterial({ color: '#E9EAEC', roughness: 0.42, clearcoat: 0.6, clearcoatRoughness: 0.12, emissive: '#E9EAEC', emissiveIntensity: 0.12, vertexColors: true }),
  ink: print(C.ink), grey: print(C.grey), green: print(C.green), bolt: print(C.bolt), white: print(C.white, { roughness: 0.5 }), mint: print(C.mint, { roughness: 0.6 }),
};
export const enamel = (c = '#0B7B52', em = C.green) => new THREE.MeshPhysicalMaterial({ color: c, roughness: 0.3, specularIntensity: 0.0, clearcoat: 0.7, clearcoatRoughness: 0.06, emissive: em, emissiveIntensity: 0.04 });

export function setAO(geo, fn) { const p = geo.attributes.position, c = new Float32Array(p.count * 3); for (let i = 0; i < p.count; i++) { const v = fn(p.getX(i), p.getY(i), p.getZ(i)); c[i * 3] = c[i * 3 + 1] = c[i * 3 + 2] = v; } geo.setAttribute('color', new THREE.BufferAttribute(c, 3)); }
export function lift(mesh, y) { mesh.position.y = y; return mesh; }

// Baked soft shadows of raised pieces, as a multiply layer on the surface under them.
export function bakeOverlay(rect, items, ppu = 300) {
  const k = ppu / 100, cv = document.createElement('canvas'); cv.width = Math.round(rect.w * k); cv.height = Math.round(rect.h * k);
  const ctx = cv.getContext('2d'); ctx.fillStyle = '#fff'; ctx.fillRect(0, 0, cv.width, cv.height);
  for (const it of items) for (const [op, sig, ox, oz] of it.layers) {
    ctx.save(); ctx.filter = `blur(${(sig * ppu).toFixed(2)}px)`; ctx.globalAlpha = op;
    ctx.setTransform(k, 0, 0, k, (-rect.x + ox * 100) * k, (-rect.y + oz * 100) * k); ctx.fillStyle = '#000'; ctx.fill(E.path2D(it.path), 'nonzero'); ctx.restore();
  }
  const tex = new THREE.CanvasTexture(cv); tex.colorSpace = THREE.NoColorSpace; tex.anisotropy = E.maxAniso; tex.generateMipmaps = true; tex.minFilter = THREE.LinearMipmapLinearFilter;
  const mat = new THREE.MeshBasicMaterial({ map: tex, blending: THREE.MultiplyBlending, transparent: true, depthWrite: false, toneMapped: false, premultipliedAlpha: false });
  const g = new THREE.PlaneGeometry(rect.w / 100, rect.h / 100); g.rotateX(-Math.PI / 2);
  const m = new THREE.Mesh(g, mat); m.position.set(X(rect.x + rect.w / 2), 0, Z(rect.y + rect.h / 2)); m.renderOrder = 5; return m;
}
export const SHADOW_APPLIED = [[0.45, 0.012, -0.003, 0.006], [0.22, 0.06, -0.03, 0.05]];
export const SHADOW_SMALL = [[0.35, 0.010, -0.002, 0.004], [0.15, 0.04, -0.02, 0.035]];
export const TILE_SHADOW = [[0.28, 0.10, -0.02, 0.04], [0.18, 0.75, -0.10, 0.22], [0.05, 2.4, -0.2, 0.5]];
export const SLAB = { w: 14.2, l: 29.68, h: 1.4, r: 2.2 };
export const SLAB_SHADOW = [[0.25, 0.30, -0.05, 0.10], [0.20, 2.4, -0.35, 0.80], [0.05, 7, -0.5, 1.2]];

// iOS composites in display space; this renderer blends in linear light. Pick the colour and alpha that give the same
// result as `rgb` at alpha `a` over a white surface of linear value `lw`.
export const toLin = v => v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4), toSRGB = v => v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
export function haloOver(mat, a, lw, rgb = [12, 123, 83]) {
  if (a <= 0.002) { mat.opacity = 0; return; }
  const sw = toSRGB(lw), lt = rgb.map(c => toLin((1 - a) * sw + a * c / 255));
  const a2 = Math.min(0.999, Math.max(0.001, 1 - Math.min(...lt) / lw));
  mat.color.setRGB(...lt.map(l => Math.max(0, (l - (1 - a2) * lw) / a2)), THREE.LinearSRGBColorSpace); mat.opacity = a2;
}

export function makeStage(poolC, sig) {
  const scene = new THREE.Scene(); scene.environment = ENV.env; scene.environmentIntensity = 1.08;
  const key = new THREE.DirectionalLight(0xffffff, 0.5); key.position.copy(E.keyDir(45, 60).multiplyScalar(100)); scene.add(key);
  const floor = E.makeFloor(); floor.u.uPoolC.value.set(poolC[0], poolC[1]); floor.u.uSig.value = sig; scene.add(floor.mesh);
  return { scene, floor, key };
}
// move a pose's target so that `world` lands on output pixel px
export function aim(pose, world, px) {
  const p = Object.assign({}, pose, { t: pose.t ? pose.t.slice() : world.slice() });
  for (let i = 0; i < 4; i++) {
    const q = E.project(p, world), dxp = px[0] - q[0], dyp = px[1] - q[1];
    const a = E.project(p, [world[0] + 1, world[1], world[2]]), b = E.project(p, [world[0], world[1], world[2] + 1]);
    const j11 = a[0] - q[0], j21 = a[1] - q[1], j12 = b[0] - q[0], j22 = b[1] - q[1], det = j11 * j22 - j12 * j21;
    const du = (dxp * j22 - j12 * dyp) / det, dv = (j11 * dyp - j21 * dxp) / det;
    p.t[0] -= du; p.t[2] -= dv;
  }
  return p;
}
// blend two aimed poses: angles and target linearly, scale and aperture in log space
export function mixPose(A, B, u) {
  return { e: E.lerp(A.e, B.e, u), a: E.lerp(A.a, B.a, u), vfov: E.lerp(A.vfov, B.vfov, u),
    s: Math.exp(E.lerp(Math.log(A.s), Math.log(B.s), u)), R: Math.exp(E.lerp(Math.log(A.R), Math.log(B.R), u)),
    t: [0, 1, 2].map(i => E.lerp(A.t[i], B.t[i], u)) };
}
export const mix3 = (a, b, u) => [0, 1, 2].map(i => E.lerp(a[i], b[i], u));

// the white slab body (the screen as an object)
export function slabBody() {
  const body = E.pieceMesh([E.rrShape(SLAB.w, SLAB.l, SLAB.r, 0, 0)], SLAB.h, MAT.slab, { bevel: 0.42, seg: 12, curve: 48 });
  setAO(body.userData.caps.geometry, () => 1); setAO(body.userData.sides.geometry, (x, y) => 0.78 + 0.22 * Math.min(1, Math.max(0, y / 0.7)));
  return body;
}
export const SCREEN_SHAPE = () => E.cleanShapes([E.rrShape(13.2, 28.68, 1.7, 0, 0)], 48);
export const VS_WORLD = 'varying vec3 vW; void main(){ vec4 w = modelMatrix * vec4(position, 1.0); vW = w.xyz; gl_Position = projectionMatrix * viewMatrix * w; }';

// glass over a display: `ui` = { uniforms, glsl } where glsl defines uiTex(vec2 world, float bias) and uiSoft(vec2 world)
export const GLASS = [];
const KEYXZ = (() => { const k = E.keyDir(45, 60); return new THREE.Vector2(k.x, k.z).normalize(); })();
export function glassMaterial(ui, planeY, o = {}) {
  const m = new THREE.ShaderMaterial({
    uniforms: Object.assign({}, ui.uniforms, {
      uPlaneY: { value: planeY }, uIor: { value: o.ior ?? 1.5 }, uVeil: { value: o.veil ?? 0.30 }, uFrost: { value: o.frost ?? 0.10 }, uFrostMix: { value: o.frostMix ?? 0.5 },
      uSample: { value: 0 }, uRimK: { value: o.rimK ?? 0.35 }, uRimO: { value: o.rimO ?? 0.12 }, uAbs: { value: new THREE.Vector3(0.10, 0.07, 0.06) },
      uKey: { value: KEYXZ }, uNScale: { value: new THREE.Vector3(1, 1, 1) }, uLens: { value: 1 },
    }),
    vertexShader: `varying vec3 vW, vN; uniform vec3 uNScale;
      void main(){ vec4 w = modelMatrix * vec4(position, 1.0); vW = w.xyz; vN = normalize(normal * uNScale); gl_Position = projectionMatrix * viewMatrix * w; }`,
    fragmentShader: `varying vec3 vW, vN; uniform float uPlaneY, uIor, uVeil, uFrost, uFrostMix, uSample, uRimK, uRimO, uLens; uniform vec3 uAbs; uniform vec2 uKey;
      ` + ui.glsl + U.ENV_GLSL + `
      float h12(vec2 p){ vec3 p3 = fract(vec3(p.xyx) * 0.1031); p3 += dot(p3, p3.yzx + 33.33); return fract((p3.x + p3.y) * p3.z); }
      void main(){
        vec3 N = normalize(vN), V = normalize(vW - cameraPosition);
        N = normalize(mix(vec3(0.0, 1.0, 0.0), N, uLens));
        float cosi = clamp(dot(-V, N), 0.0, 1.0), F = 0.04 + 0.96 * pow(1.0 - cosi, 5.0);
        vec3 sharp = vec3(0.0); vec2 hit0 = vW.xz; float s0 = 0.0;
        for (int ch = 0; ch < 3; ch++) {
          float ior = uIor + (float(ch) - 1.0) * 0.012 * step(1.02, uIor);
          vec3 T = refract(V, N, 1.0 / ior); float s = (vW.y - uPlaneY) / max(-T.y, 0.08); vec2 hit = vW.xz + T.xz * s;
          vec3 c = uiTex(hit, 0.0); if (ch == 0) sharp.r = c.r; else if (ch == 1) { sharp.g = c.g; hit0 = hit; s0 = s; } else sharp.b = c.b;
        }
        float slope = 1.0 - N.y, rim = smoothstep(0.015, 0.45, slope);
        float rot = 6.2831853 * fract(h12(gl_FragCoord.xy) + uSample * 0.61803), jit = fract(h12(gl_FragCoord.yx + 7.3) + uSample * 0.7548);
        vec3 blur = uiSoft(hit0 + uFrost * sqrt(jit) * vec2(cos(rot), sin(rot)));
        vec3 col = mix(sharp, blur, mix(uFrostMix, uFrostMix * 0.45, rim)) * exp(-uAbs * s0);
        col = mix(col, vec3(1.0), uVeil);
        float side = 0.5 + 0.5 * dot(normalize(N.xz + vec2(1e-5)), uKey);
        float refl = clamp(F + rim * mix(uRimO, uRimK, side * side), 0.0, 1.0);
        col = mix(col, vec3(envL(reflect(V, N), 1.0)) * vec3(1.0, 1.0, 1.012), refl);
        gl_FragColor = vec4(col, 1.0);
      }`,
  });
  GLASS.push(m); return m;
}
export function glassPiece(w, h, r, height, bezel, mat) {
  return E.pieceMesh([E.rrShape(w, h, r, 0, 0)], height, mat, { bevel: height, bevelSize: bezel, seg: 14, curve: 40, crease: 1.2 });
}
// a soft additive light band that crosses a rounded-rectangle piece once (uP: position along the sweep, uI: strength)
export function glintPlane(w, h, r, sigma = 0.13, tint = [0.92, 1.0, 0.96]) {
  const m = new THREE.Mesh(new THREE.PlaneGeometry(w, h).rotateX(-Math.PI / 2), new THREE.ShaderMaterial({
    uniforms: { uP: { value: -9 }, uI: { value: 0 } }, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending,
    vertexShader: 'varying vec2 vP; void main(){ vP = position.xz; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }',
    fragmentShader: `varying vec2 vP; uniform float uP, uI;
      float sdRR(vec2 p, vec2 h, float r){ vec2 q = abs(p) - h + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }
      void main(){ float d = dot(vP, normalize(vec2(1.0, 0.42))) - uP; float band = exp(-d * d / (2.0 * ${sigma.toFixed(3)} * ${sigma.toFixed(3)}));
        float m = 1.0 - smoothstep(-0.006, 0.004, sdRR(vP, vec2(${(w / 2 - 0.022).toFixed(4)}, ${(h / 2 - 0.022).toFixed(4)}), ${r.toFixed(4)}));
        gl_FragColor = vec4(vec3(${tint.join(',')}) * band * uI * m, 1.0); }` }));
  m.renderOrder = 8; return m;
}

// ---------- captions (screen space, in the floor) ----------
export function caption(lines, alpha, rise, y0 = 0.84, size = 66, lh = 0.044, fk = 's', track = -0.022) {
  const ctx = E.capCtx; ctx.save(); ctx.globalAlpha = alpha;
  const n = lines.length; lines.forEach((ln, i) => {
    const yb = (n === 1 ? y0 : y0 - lh / 2 * (n - 1) + lh * i) * H + rise;
    const segs = ln.map(([s, c]) => ({ s, c, t: typeset(fk, s, size, 0, track) }));
    const wd = segs.reduce((a, q) => a + q.t.adv + track * size, 0) - track * size; let x = (W - wd) / 2;
    for (const q of segs) { ctx.fillStyle = q.c || C.ink; ctx.fill(E.path2D({ commands: shift(q.t.cmds, x, yb) })); x += q.t.adv + track * size; }
  }); ctx.restore();
}
// a two-line caption that comes in line by line and stays: [line1, line2 in the accent]
export function twoLines(t, tIn, l1, l2, y1 = 0.82, y2 = 0.864, size = 70) {
  E.capCtx.clearRect(0, 0, W, H); if (t < tIn) return false;
  const a1 = E.CAPIN(E.seg(t, tIn, tIn + 0.4)), a2 = E.CAPIN(E.seg(t, tIn + 0.14, tIn + 0.54));
  caption([[[l1, C.ink]]], a1, 16 * (1 - a1), y1, size, 0, 'ds', -0.018);
  if (a2 > 0) caption([[[l2, C.green]]], a2, 16 * (1 - a2), y2, size, 0, 'ds', -0.018);
  return true;
}
// roll one print out and another in through a line box (masks set by the caller): r 0 -> 1
export function roll(a, b, r, trav) {
  a.position.z = -trav * r; a.material.opacity = 1 - E.clamp01(r * 1.6); b.position.z = trav * (1 - r); b.material.opacity = E.clamp01((r - 0.25) * 1.6);
  a.visible = a.material.opacity > 0.001; b.visible = b.material.opacity > 0.001;
}
export const FPS = 30;
