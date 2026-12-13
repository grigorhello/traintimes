// Offline accumulation renderer for the preview film: thin-lens depth of field, sub-pixel AA,
// calibrated studio floor with analytic shadows, soft-box environment, vector text helpers.
import * as THREE from 'three';
import opentype from 'opentype';
import { toCreasedNormals } from 'three/addons/utils/BufferGeometryUtils.js';
export { THREE, opentype };

const _QS = new URLSearchParams(location.search);
export const W = +(_QS.get('w') || 886), H = +(_QS.get('h') || 1920);   // output size; the header loop asks for 21:9
const canvas = document.getElementById('c');
export const renderer = new THREE.WebGLRenderer({ canvas, antialias: false, alpha: false, preserveDrawingBuffer: true });
renderer.setPixelRatio(1); renderer.setSize(W, H, false);
renderer.toneMapping = THREE.NoToneMapping;
renderer.outputColorSpace = THREE.LinearSRGBColorSpace;
export const maxTex = renderer.capabilities.maxTextureSize;
export const maxAniso = renderer.capabilities.getMaxAnisotropy();

const rtScene = new THREE.WebGLRenderTarget(W, H, { type: THREE.HalfFloatType, depthBuffer: true, minFilter: THREE.NearestFilter, magFilter: THREE.NearestFilter });
const mkAcc = () => new THREE.WebGLRenderTarget(W, H, { type: THREE.FloatType, depthBuffer: false, minFilter: THREE.NearestFilter, magFilter: THREE.NearestFilter });
let accA = mkAcc(), accB = mkAcc();

const fsScene = new THREE.Scene(), fsCam = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1);
const fsMesh = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), null); fsMesh.frustumCulled = false; fsScene.add(fsMesh);
const VS = 'varying vec2 vUv; void main(){ vUv = uv; gl_Position = vec4(position.xy, 0.0, 1.0); }';
const accMat = new THREE.ShaderMaterial({
  uniforms: { tPrev: { value: null }, tNew: { value: null }, uW: { value: 1 }, uFirst: { value: 1 } },
  vertexShader: VS, depthTest: false, depthWrite: false,
  fragmentShader: `uniform sampler2D tPrev, tNew; uniform float uW, uFirst; varying vec2 vUv;
  void main(){ vec3 p = uFirst > 0.5 ? vec3(0.0) : texture2D(tPrev, vUv).rgb; gl_FragColor = vec4(p + texture2D(tNew, vUv).rgb * uW, 1.0); }`
});
export const capCanvas = document.createElement('canvas'); capCanvas.width = W; capCanvas.height = H;
export const capCtx = capCanvas.getContext('2d');
const capTex = new THREE.CanvasTexture(capCanvas); capTex.colorSpace = THREE.NoColorSpace; capTex.minFilter = capTex.magFilter = THREE.NearestFilter; capTex.generateMipmaps = false;
capTex.premultiplyAlpha = true;
const resMat = new THREE.ShaderMaterial({
  uniforms: { tAcc: { value: null }, tCap: { value: capTex }, uSeed: { value: 0 }, uVig: { value: 0.03 }, uCap: { value: 0 }, uExp: { value: 1 } },
  vertexShader: VS, depthTest: false, depthWrite: false,
  fragmentShader: `uniform sampler2D tAcc, tCap; uniform float uSeed, uVig, uCap, uExp; varying vec2 vUv;
  vec3 shoulder(vec3 x){ return mix(x, 0.85 + 0.15 * tanh((x - 0.85) / 0.15), step(0.85, x)); }
  vec3 oetf(vec3 c){ return mix(12.92 * c, 1.055 * pow(max(c, 1e-6), vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)); }
  float hash(vec2 p){ vec3 p3 = fract(vec3(p.xyx) * 0.1031); p3 += dot(p3, p3.yzx + 33.33); return fract((p3.x + p3.y) * p3.z); }
  void main(){
    vec3 c = max(texture2D(tAcc, vUv).rgb, 0.0) * uExp;
    vec2 q = vUv - 0.5; c *= 1.0 - uVig * dot(q, q) / 0.5;
    c = oetf(shoulder(c));
    if (uCap > 0.5) { vec4 cap = texture2D(tCap, vUv); c = c * (1.0 - cap.a) + cap.rgb; }
    vec2 f = gl_FragCoord.xy + vec2(uSeed * 13.1, uSeed * 7.7);
    c += (hash(f) + hash(f + 19.19) - 1.0) / 255.0;
    c += (hash(f + 3.3) + hash(f + 41.7) + hash(f + 77.1) + hash(f + 113.3) - 2.0) * 1.732 * (0.8 / 255.0);
    gl_FragColor = vec4(c, 1.0);
  }`
});
function pass(mat, target) { fsMesh.material = mat; renderer.setRenderTarget(target); renderer.render(fsScene, fsCam); }

// ---------- camera with a thin lens ----------
export const cam = new THREE.PerspectiveCamera(20, W / H, 1, 1000);
const rad = d => d * Math.PI / 180;
function halton(i, b) { let f = 1, r = 0; while (i > 0) { f /= b; r += f * (i % b); i = Math.floor(i / b); } return r; }
function concentric(u, v) { const a = 2 * u - 1, b = 2 * v - 1; if (a === 0 && b === 0) return [0, 0]; let r, th; if (Math.abs(a) > Math.abs(b)) { r = a; th = Math.PI / 4 * (b / a); } else { r = b; th = Math.PI / 2 - Math.PI / 4 * (a / b); } return [r * Math.cos(th), r * Math.sin(th)]; }
export function lensSample(k) { return concentric(halton(k + 1, 5), halton(k + 1, 7)); }   // the lens position renderAccum gives sample k (times the pose's R)
const _m = new THREE.Matrix4(), _q = new THREE.Quaternion();
// pose: { t:[x,y,z], e, a, s, vfov, R, f:[x,y,z] focus point (optional) }
export function frameOf(p) {
  const e = rad(p.e), a = rad(p.a), vf = rad(p.vfov);
  const d = H / (2 * p.s * Math.tan(vf / 2));
  const dir = new THREE.Vector3(Math.sin(a) * Math.cos(e), Math.sin(e), Math.cos(a) * Math.cos(e));
  const target = new THREE.Vector3(...p.t), pos = target.clone().addScaledVector(dir, d);
  const upv = p.e > 89.9999 ? new THREE.Vector3(0, 0, -1) : new THREE.Vector3(0, 1, 0);
  _m.lookAt(pos, target, upv); const q = new THREE.Quaternion().setFromRotationMatrix(_m);
  const right = new THREE.Vector3(1, 0, 0).applyQuaternion(q), up = new THREE.Vector3(0, 1, 0).applyQuaternion(q), fwd = new THREE.Vector3(0, 0, -1).applyQuaternion(q);
  const df = p.f ? new THREE.Vector3(...p.f).sub(pos).dot(fwd) : d;
  return { pos, q, right, up, fwd, d, df, vf, R: p.R || 0 };
}
function applyCam(F, jx, jy, ox, oy) {
  const n = Math.max(0.5, F.d * 0.3), f = F.d * 3 + 60;
  const top = n * Math.tan(F.vf / 2), rgt = top * W / H;
  const px = 2 * rgt / W, py = 2 * top / H;
  const sx = jx * px - ox * n / F.df, sy = jy * py - oy * n / F.df;
  cam.projectionMatrix.makePerspective(-rgt + sx, rgt + sx, top + sy, -top + sy, n, f);
  cam.projectionMatrixInverse.copy(cam.projectionMatrix).invert();
  cam.position.copy(F.pos).addScaledVector(F.right, ox).addScaledVector(F.up, oy);
  cam.quaternion.copy(F.q); cam.updateMatrixWorld(true);
}
// world point -> output pixel (for layout checks)
export function project(p, v) {
  const F = frameOf(p); applyCam(F, 0, 0, 0, 0);
  const w = new THREE.Vector3(...v).project(cam); return [(w.x * 0.5 + 0.5) * W, (1 - (w.y * 0.5 + 0.5)) * H];
}
// circle of confusion diameter in px for a world point
export function cocOf(p, v) { const F = frameOf(p); const z = new THREE.Vector3(...v).sub(F.pos).dot(F.fwd); return Math.abs(2 * F.R * (1 / F.df - 1 / z)) * z * (H / (2 * Math.tan(F.vf / 2) * z)); }

// at(k) -> { scene, pose, caption?:bool, exposure? } ; called per sample so time jitter can move things
export function renderAccum(at, N, opt = {}) {
  let first = true, last = null;
  for (let k = 0; k < N; k++) {
    const st = at(k, N); last = st;
    const F = frameOf(st.pose);
    const jx = halton(k + 1, 2) - 0.5, jy = halton(k + 1, 3) - 0.5;
    const [lx, ly] = concentric(halton(k + 1, 5), halton(k + 1, 7));
    applyCam(F, jx * (opt.aa || 1), jy * (opt.aa || 1), lx * F.R, ly * F.R);
    renderer.setRenderTarget(rtScene); renderer.setClearColor(0x000000, 1); renderer.clear(); renderer.render(st.scene, cam);
    accMat.uniforms.tPrev.value = accA.texture; accMat.uniforms.tNew.value = rtScene.texture; accMat.uniforms.uW.value = 1 / N; accMat.uniforms.uFirst.value = first ? 1 : 0;
    pass(accMat, accB); const t = accA; accA = accB; accB = t; first = false;
  }
  resMat.uniforms.tAcc.value = accA.texture; resMat.uniforms.uSeed.value = opt.seed || 0; resMat.uniforms.uCap.value = opt.caption ? 1 : 0;
  resMat.uniforms.uExp.value = opt.exposure || 1; resMat.uniforms.uVig.value = opt.vignette ?? 0.03;
  if (opt.caption) capTex.needsUpdate = true;
  pass(resMat, null);
  return last;
}
// read the linear accumulated value at an output pixel (for calibration)
export function readLinear(x, y) { const b = new Float32Array(4); renderer.readRenderTargetPixels(accA, Math.round(x), Math.round(H - 1 - y), 1, 1, b); return [b[0], b[1], b[2]]; }

// ---------- environment: soft boxes painted into an equirect ----------
const sstep = (a, b, x) => { const t = Math.min(1, Math.max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t); };
export function envRadianceJS(boxes, az, el) {
  let L = 0.45 + (0.62 - 0.45) * sstep(-6, 6, el);
  for (const b of boxes) {
    let da = Math.abs(((az - b.az + 540) % 360) - 180), de = Math.abs(el - b.el);
    const m = (1 - sstep(b.w / 2 - b.fall / 2, b.w / 2 + b.fall / 2, da)) * (1 - sstep(b.h / 2 - b.fall / 2, b.h / 2 + b.fall / 2, de));
    L = L + (b.L - L) * m;
  }
  return L;
}
export const BOXES = [
  { az: 45, el: 60, w: 60, h: 36, L: 1.6, fall: 8 },      // key soft box
  { az: 0, el: 43, w: 110, h: 10, L: 2.2, fall: 4 },      // strip
  { az: 0, el: 58, w: 40, h: 20, L: 0.18, fall: 6 },      // top-back flag
  { az: -150, el: 35, w: 90, h: 50, L: 0.90, fall: 15 },  // fill
  { az: 95, el: 14, w: 50, h: 28, L: 0.25, fall: 6 },     // side flag
];
const pmrem = new THREE.PMREMGenerator(renderer);
export function makeEnv(boxes) {
  const w = 1024, h = 512, data = new Uint16Array(w * h * 4);
  for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) {
    const lat = ((j + 0.5) / h - 0.5) * Math.PI, phi = ((i + 0.5) / w - 0.5) * 2 * Math.PI;
    const dx = Math.cos(phi) * Math.cos(lat), dz = Math.sin(phi) * Math.cos(lat);
    const az = Math.atan2(dx, -dz) * 180 / Math.PI, el = lat * 180 / Math.PI;
    const L = envRadianceJS(boxes, az, el), o = (j * w + i) * 4, hf = THREE.DataUtils.toHalfFloat(L);
    data[o] = hf; data[o + 1] = hf; data[o + 2] = THREE.DataUtils.toHalfFloat(L * 1.012); data[o + 3] = THREE.DataUtils.toHalfFloat(1);
  }
  const tex = new THREE.DataTexture(data, w, h, THREE.RGBAFormat, THREE.HalfFloatType);
  tex.mapping = THREE.EquirectangularReflectionMapping; tex.colorSpace = THREE.LinearSRGBColorSpace;
  tex.minFilter = tex.magFilter = THREE.LinearFilter; tex.wrapS = THREE.RepeatWrapping; tex.needsUpdate = true;
  const env = pmrem.fromEquirectangular(tex).texture;
  return { equirect: tex, env };
}
export const keyDir = (az, el) => new THREE.Vector3(Math.sin(rad(az)) * Math.cos(rad(el)), Math.sin(rad(el)), -Math.cos(rad(az)) * Math.cos(rad(el)));

// ---------- floor: unlit calibrated gradient with analytic soft shadows ----------
const SH = `
float erf_(float x){ float a = abs(x); float t = 1.0 + a * (0.278393 + a * (0.230389 + a * (0.000972 + a * 0.078108))); t *= t; t *= t; return sign(x) * (1.0 - 1.0 / t); }
float sdRR(vec2 p, vec2 c, vec2 h, float r){ vec2 q = abs(p - c) - h + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }
float soft(float d, float s){ return 0.5 - 0.5 * erf_(d / (s * 1.41421356)); }
`;
export const MAXC = 6;
export function shadowUniforms() {
  return {
    uNC: { value: 0 },
    uCR: { value: Array.from({ length: MAXC }, () => new THREE.Vector4()) },   // cx, cz, hx, hz
    uCr: { value: new Array(MAXC).fill(0) },                                   // corner radius
    uL0: { value: Array.from({ length: MAXC }, () => new THREE.Vector4()) },   // opacity, sigma, offx, offz (contact)
    uL1: { value: Array.from({ length: MAXC }, () => new THREE.Vector4()) },   // ambient
    uL2: { value: Array.from({ length: MAXC }, () => new THREE.Vector4()) },   // wide
  };
}
export const SHADOW_GLSL = SH + `
uniform int uNC; uniform vec4 uCR[${MAXC}]; uniform float uCr[${MAXC}]; uniform vec4 uL0[${MAXC}], uL1[${MAXC}], uL2[${MAXC}];
float shadowAt(vec2 p){ float m = 1.0;
  for (int i = 0; i < ${MAXC}; i++) { if (i >= uNC) break;
    vec2 c = uCR[i].xy, h = uCR[i].zw; float r = uCr[i];
    m *= 1.0 - uL0[i].x * soft(sdRR(p - uL0[i].zw, c, h, r), uL0[i].y);
    m *= 1.0 - uL1[i].x * soft(sdRR(p - uL1[i].zw, c, h, r), uL1[i].y);
    m *= 1.0 - uL2[i].x * soft(sdRR(p - uL2[i].zw, c, h, r), uL2[i].y);
  } return m; }
`;
export function setCasters(u, list) {
  u.uNC.value = list.length;
  list.forEach((c, i) => {
    u.uCR.value[i].set(c.cx, c.cz, c.hx, c.hz); u.uCr.value[i] = c.r;
    const L = c.layers; for (let k = 0; k < 3; k++) { const l = L[k] || [0, 1, 0, 0]; u['uL' + k].value[i].set(l[0], l[1], l[2], l[3]); }
  });
}
export function makeFloor() {
  const u = Object.assign({
    uPool: { value: new THREE.Vector3(0.871, 0.888, 0.913) }, uCorner: { value: new THREE.Vector3(0.672, 0.694, 0.730) },
    uPoolC: { value: new THREE.Vector2(0, 0) }, uSig: { value: 22 }, uSh: { value: 1 },
  }, shadowUniforms());
  const mat = new THREE.ShaderMaterial({
    uniforms: u,
    vertexShader: 'varying vec3 vW; void main(){ vec4 w = modelMatrix * vec4(position, 1.0); vW = w.xyz; gl_Position = projectionMatrix * viewMatrix * w; }',
    fragmentShader: `varying vec3 vW; uniform vec3 uPool, uCorner; uniform vec2 uPoolC; uniform float uSig, uSh;` + SHADOW_GLSL + `
    void main(){ vec2 p = vW.xz; vec2 d = p - uPoolC; float g = exp(-dot(d, d) / (2.0 * uSig * uSig));
      vec3 c = mix(uCorner, uPool, g); c *= mix(1.0, shadowAt(p), uSh); gl_FragColor = vec4(c, 1.0); }`
  });
  const mesh = new THREE.Mesh(new THREE.PlaneGeometry(4000, 4000), mat); mesh.rotation.x = -Math.PI / 2; mesh.frustumCulled = false;
  return { mesh, u };
}

// ---------- geometry helpers ----------
export function rrShape(w, h, r, cx = 0, cy = 0) {
  const s = new THREE.Shape(), x = cx - w / 2, y = cy - h / 2; r = Math.min(r, w / 2, h / 2);
  s.moveTo(cx, y); s.lineTo(x + w - r, y); s.absarc(x + w - r, y + r, r, -Math.PI / 2, 0); s.lineTo(x + w, y + h - r); s.absarc(x + w - r, y + h - r, r, 0, Math.PI / 2);
  s.lineTo(x + r, y + h); s.absarc(x + r, y + h - r, r, Math.PI / 2, Math.PI); s.lineTo(x, y + r); s.absarc(x + r, y + r, r, Math.PI, Math.PI * 1.5); s.lineTo(cx, y); return s;
}
function sliceGeo(g, start, count) {
  const o = new THREE.BufferGeometry();
  for (const k of ['position', 'uv']) { const a = g.attributes[k]; if (!a) continue; o.setAttribute(k, new THREE.BufferAttribute(a.array.slice(start * a.itemSize, (start + count) * a.itemSize), a.itemSize)); }
  return o;
}
// Bevels of font outlines leave zero-area triangles at tight inner corners; their normals are garbage and glint. Drop them.
function dropSlivers(g) {
  const p = g.attributes.position.array, uv = g.attributes.uv ? g.attributes.uv.array : null, keepP = [], keepU = [];
  const a = new THREE.Vector3(), b = new THREE.Vector3(), c = new THREE.Vector3();
  for (let i = 0; i < p.length; i += 9) {
    a.set(p[i], p[i + 1], p[i + 2]); b.set(p[i + 3], p[i + 4], p[i + 5]); c.set(p[i + 6], p[i + 7], p[i + 8]);
    const ab = b.clone().sub(a), ac = c.clone().sub(a), area = ab.clone().cross(ac).length() * 0.5;
    const longest = Math.max(ab.length(), ac.length(), c.clone().sub(b).length());
    if (area < 1e-9 || area < 1e-3 * longest * longest) continue;
    for (let k = 0; k < 9; k++) keepP.push(p[i + k]);
    if (uv) { const j = i / 3 * 2; for (let k = 0; k < 6; k++) keepU.push(uv[j + k]); }
  }
  const o = new THREE.BufferGeometry(); o.setAttribute('position', new THREE.BufferAttribute(new Float32Array(keepP), 3));
  if (uv) o.setAttribute('uv', new THREE.BufferAttribute(new Float32Array(keepU), 2));
  return o;
}
// A raised piece: flat caps + smooth rounded-over sides. Shapes live in the XY plane (Y = -world z); result is laid flat (top at y = height).
// Outlines from fonts and traces carry near-duplicate points at joins; an inset bevel spikes there. Resample to clean polylines.
export function cleanShapes(shapes, curve = 24, eps = 0.004) {
  const tidy = pts => { const o = []; for (const p of pts) { if (!o.length || o[o.length - 1].distanceTo(p) > eps) o.push(p); } while (o.length > 3 && o[0].distanceTo(o[o.length - 1]) <= eps) o.pop(); return o; };
  return (Array.isArray(shapes) ? shapes : [shapes]).map(sh => { const ex = sh.extractPoints(curve); const n = new THREE.Shape(tidy(ex.shape)); n.holes = ex.holes.map(h => new THREE.Path(tidy(h))).filter(h => h.getPoints().length > 2); return n; });
}
export function piece(shapes, height, { bevel = 0.01, bevelSize, seg = 6, curve = 24, crease = 0.6 } = {}) {
  const bs = bevelSize ?? bevel;
  const g = new THREE.ExtrudeGeometry(cleanShapes(shapes, curve), { depth: height, bevelEnabled: bevel > 0, bevelThickness: bevel, bevelSize: bs, bevelOffset: -bs, bevelSegments: seg, curveSegments: curve, steps: 1 });
  g.translate(0, 0, -bevel);
  const parts = [[], []];
  for (const gr of g.groups) parts[gr.materialIndex === 0 ? 0 : 1].push(sliceGeo(g, gr.start, gr.count));
  const join = list => { if (list.length === 1) return list[0]; const o = new THREE.BufferGeometry();
    for (const k of ['position', 'uv']) { const n = list.reduce((a, q) => a + q.attributes[k].array.length, 0), arr = new Float32Array(n); let off = 0; for (const q of list) { arr.set(q.attributes[k].array, off); off += q.attributes[k].array.length; } o.setAttribute(k, new THREE.BufferAttribute(arr, list[0].attributes[k].itemSize)); } return o; };
  let caps = join(parts[0]), sides = dropSlivers(join(parts[1]));
  caps.computeVertexNormals(); sides = toCreasedNormals(sides, crease);
  for (const gg of [caps, sides]) gg.rotateX(-Math.PI / 2);
  return { caps, sides };
}
export function pieceMesh(shapes, height, mat, o = {}) {
  const { caps, sides } = piece(shapes, height, o); const g = new THREE.Group();
  const a = new THREE.Mesh(caps, o.capMat || mat), b = new THREE.Mesh(sides, o.sideMat || mat); g.add(a, b); g.userData = { caps: a, sides: b }; return g;
}
export function flat(shapes, mat, curve = 16) { const g = new THREE.ShapeGeometry(shapes, curve); g.rotateX(-Math.PI / 2); return new THREE.Mesh(g, mat); }

// ---------- fonts and vector text (screenshot px in, world units out; 1 unit = 100 px, origin at 660,1434) ----------
export const fonts = {};
export async function loadFonts() {
  const list = { r: 'Inter-Regular', m: 'Inter-Medium', s: 'Inter-SemiBold', b: 'Inter-Bold', dm: 'InterDisplay-Medium', ds: 'InterDisplay-SemiBold', db: 'InterDisplay-Bold' };
  for (const [k, f] of Object.entries(list)) fonts[k] = opentype.parse(await (await fetch('fonts/' + f + '.otf')).arrayBuffer());
}
export const X = sx => (sx - 660) / 100, Z = sy => (sy - 1434) / 100;
export function textPath(fk, str, sx, sy, size, { align = 'l', track = 0 } = {}) {
  const f = fonts[fk], opt = { kerning: true, letterSpacing: track };
  const wd = f.getAdvanceWidth(str, size, opt) - track * size;
  if (align === 'r') sx -= wd; else if (align === 'c') sx -= wd / 2;
  return { path: f.getPath(str, sx, sy, size, opt), x0: sx, x1: sx + wd, w: wd };
}
export function pathShapes(path) {
  const sp = new THREE.ShapePath();
  for (const c of path.commands) {
    if (c.type === 'M') sp.moveTo(X(c.x), -Z(c.y)); else if (c.type === 'L') sp.lineTo(X(c.x), -Z(c.y));
    else if (c.type === 'C') sp.bezierCurveTo(X(c.x1), -Z(c.y1), X(c.x2), -Z(c.y2), X(c.x), -Z(c.y));
    else if (c.type === 'Q') sp.quadraticCurveTo(X(c.x1), -Z(c.y1), X(c.x), -Z(c.y));
  }
  // the largest contour is always an outer one: pick the winding flag that makes it solid
  let best = null, bestA = 0;
  for (const sub of sp.subPaths) { const a = THREE.ShapeUtils.area(sub.getPoints(8)); if (Math.abs(a) > Math.abs(bestA)) { bestA = a; best = sub; } }
  return sp.toShapes(bestA > 0);
}
export function path2D(path) {
  const p = new Path2D();
  for (const c of path.commands) {
    if (c.type === 'M') p.moveTo(c.x, c.y); else if (c.type === 'L') p.lineTo(c.x, c.y);
    else if (c.type === 'C') p.bezierCurveTo(c.x1, c.y1, c.x2, c.y2, c.x, c.y); else if (c.type === 'Q') p.quadraticCurveTo(c.x1, c.y1, c.x, c.y); else if (c.type === 'Z') p.closePath();
  }
  return p;
}
// SVG path data (absolute or relative M L H V C S Q Z, as potrace and icon sets write it) -> opentype-like command list in screenshot px
export function svgCommands(d, ox = 0, oy = 0, k = 1) {
  const out = [], tok = d.match(/[a-zA-Z]|-?\d*\.?\d+(?:e-?\d+)?/g); let i = 0, cx = 0, cy = 0, sx = 0, sy = 0, cmd = '', px2 = 0, py2 = 0;
  const num = () => parseFloat(tok[i++]);
  while (i < tok.length) {
    if (/[a-zA-Z]/.test(tok[i])) cmd = tok[i++];
    const rel = cmd === cmd.toLowerCase(), C = cmd.toUpperCase();
    if (C === 'M') { let x = num(), y = num(); if (rel) { x += cx; y += cy; } cx = sx = x; cy = sy = y; out.push({ type: 'M', x: ox + x * k, y: oy + y * k }); cmd = rel ? 'l' : 'L'; }
    else if (C === 'L') { let x = num(), y = num(); if (rel) { x += cx; y += cy; } cx = x; cy = y; out.push({ type: 'L', x: ox + x * k, y: oy + y * k }); }
    else if (C === 'H') { let x = num(); if (rel) x += cx; cx = x; out.push({ type: 'L', x: ox + cx * k, y: oy + cy * k }); }
    else if (C === 'V') { let y = num(); if (rel) y += cy; cy = y; out.push({ type: 'L', x: ox + cx * k, y: oy + cy * k }); }
    else if (C === 'C') { let x1 = num(), y1 = num(), x2 = num(), y2 = num(), x = num(), y = num(); if (rel) { x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy; }
      out.push({ type: 'C', x1: ox + x1 * k, y1: oy + y1 * k, x2: ox + x2 * k, y2: oy + y2 * k, x: ox + x * k, y: oy + y * k }); px2 = x2; py2 = y2; cx = x; cy = y; }
    else if (C === 'S') { let x2 = num(), y2 = num(), x = num(), y = num(); if (rel) { x2 += cx; y2 += cy; x += cx; y += cy; } const x1 = 2 * cx - px2, y1 = 2 * cy - py2;
      out.push({ type: 'C', x1: ox + x1 * k, y1: oy + y1 * k, x2: ox + x2 * k, y2: oy + y2 * k, x: ox + x * k, y: oy + y * k }); px2 = x2; py2 = y2; cx = x; cy = y; }
    else if (C === 'Q') { let x1 = num(), y1 = num(), x = num(), y = num(); if (rel) { x1 += cx; y1 += cy; x += cx; y += cy; } out.push({ type: 'Q', x1: ox + x1 * k, y1: oy + y1 * k, x: ox + x * k, y: oy + y * k }); cx = x; cy = y; }
    else if (C === 'Z') { out.push({ type: 'Z' }); cx = sx; cy = sy; }
    else { i++; }
    if (C !== 'C' && C !== 'S') { px2 = cx; py2 = cy; }
  }
  return { commands: out };
}

// ---------- easing and springs (closed form) ----------
export const clamp01 = x => Math.min(1, Math.max(0, x));
export function bezier(x1, y1, x2, y2) {
  const cx = 3 * x1, bx = 3 * (x2 - x1) - cx, ax = 1 - cx - bx, cy = 3 * y1, by = 3 * (y2 - y1) - cy, ay = 1 - cy - by;
  return x => { x = clamp01(x); let t = x; for (let i = 0; i < 8; i++) { const f = ((ax * t + bx) * t + cx) * t - x, d = (3 * ax * t + 2 * bx) * t + cx; if (Math.abs(d) < 1e-6) break; t -= f / d; } return ((ay * t + by) * t + cy) * t; };
}
export const SETTLE = bezier(0.16, 1, 0.3, 1), GLIDE = bezier(0.65, 0, 0.35, 1), CAPIN = bezier(0.2, 0.8, 0.2, 1), PULL = bezier(0.45, 0, 0.12, 1), EASEOUT = bezier(0, 0, 0.58, 1);
// SwiftUI-style spring: response (s), damping fraction; returns progress 0 -> 1 at time t >= 0
export function spring(t, response, damping) {
  if (t <= 0) return 0; const w = 2 * Math.PI / response;
  if (damping >= 1) return 1 - Math.exp(-w * t) * (1 + w * t);
  const wd = w * Math.sqrt(1 - damping * damping); return 1 - Math.exp(-damping * w * t) * (Math.cos(wd * t) + (damping * w / wd) * Math.sin(wd * t));
}
export const lerp = (a, b, t) => a + (b - a) * t;
export const seg = (t, a, b) => clamp01((t - a) / (b - a));
