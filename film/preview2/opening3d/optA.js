// Preview 2, cut A, the opening: "the platform lands", a true 3D macro of the real Lock Screen card.
// Every colour is the recording's own: the screen is the recorded still (real/clean.png, prepared by prep_real2.py),
// the card is a raised tile that carries its own recorded pixels and its own light rim, the platform pill is a slot and
// a chip with the app's own digits. One pull-back ends on the still exactly as the recording shows it at zoom 1.0,
// so the film can cut to the take there. All studio light (shade, reflections, shadows) is scaled by uF, which is 0
// at the end: the last frame is the recording, pixel for pixel.
import * as K from './common.js';
const { E, THREE, W, H } = K;

const meta = await (await fetch('real/meta.json?' + Date.now())).json();
const [SW, SHT] = meta.size, G = 13.2 / SW, LEN = SHT * G;             // world units per still px; the screen is 13.2 wide
const wx = px => (px - SW / 2) * G, wz = py => (py - SHT / 2) * G;
const tClean = await new Promise((res, rej) => new THREE.TextureLoader().load('real/clean.png?' + Date.now(), t => {
  t.colorSpace = THREE.SRGBColorSpace; t.generateMipmaps = false; t.minFilter = t.magFilter = THREE.LinearFilter;
  t.wrapS = t.wrapT = THREE.MirroredRepeatWrapping; res(t); }, undefined, rej));   // past its edges the wallpaper runs on, mirrored

// The renderer's last pass bends highlights (a shoulder) before the sRGB curve. Recorded pixels are sent in bent the
// other way, so they come out as recorded. The app's white ink and the pill's white fill are laid over them the way
// iOS lays them: in encoded values.
const uF = { value: 1 };                                               // how much of the studio is on
// how tall the pieces stand: 1 in the macro, next to nothing as the camera arrives. Seen from straight above through a
// real lens, anything raised sits a fraction of a pixel away from where the recording has it (0.5 px for the card's top).
const uK = { value: 1 };
const STILL = `uniform sampler2D uTex; uniform float uF;
  vec3 unshoulder(vec3 y){ vec3 t = clamp((y - 0.85) / 0.15, 0.0, 0.9993); return mix(y, 0.85 + 0.075 * log((1.0 + t) / (1.0 - t)), step(0.85, y)); }
  vec3 oetf_(vec3 c){ return mix(12.92 * c, 1.055 * pow(max(c, 1e-6), vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)); }
  vec3 eotf_(vec3 c){ return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c)); }
  vec3 stillAt(vec2 p, float white){ vec3 e = oetf_(texture2D(uTex, vec2(p.x / 13.2 + 0.5, 0.5 - p.y / ${LEN.toFixed(5)})).rgb); return unshoulder(eotf_(mix(e, vec3(1.0), white))); }
` + K.U.ENV_GLSL;
// a face that looks up: the still under it (with `white` of the app's white over it), the studio's shadow and sheen on top
function realMat(o = {}) {
  const u = Object.assign({ uTex: { value: tClean }, uF, uWhite: { value: o.white ?? 0 }, uGain: { value: o.gain ?? 1 }, uRefl: { value: o.refl ?? 0 } }, o.shadow || E.shadowUniforms());
  return new THREE.ShaderMaterial({ uniforms: u, vertexShader: K.VS_WORLD,
    fragmentShader: 'varying vec3 vW; uniform float uWhite, uGain, uRefl;' + STILL + E.SHADOW_GLSL + `
    void main(){ vec3 c = stillAt(vW.xz, uWhite);
      vec3 lit = c * uGain * shadowAt(vW.xz) + uRefl * envL(reflect(normalize(vW - cameraPosition), vec3(0.0, 1.0, 0.0)), 3.0);
      gl_FragColor = vec4(mix(c, lit, uF), 1.0); }` });
}
// a piece's bevel and wall: the bevel shows the still as seen from above (so the card's light rim lies on its rounded
// edge), the wall takes the colour just inside its own outline and falls off toward its foot
const VS_N = 'varying vec3 vW, vN; uniform float uK; void main(){ vec4 w = modelMatrix * vec4(position, 1.0); vW = w.xyz; vec3 n = mat3(modelMatrix) * normal; n.y /= uK * uK; vN = normalize(n); gl_Position = projectionMatrix * viewMatrix * w; }';
function sideMat(o = {}) {
  const u = { uTex: { value: tClean }, uF, uK, uWhite: { value: o.white ?? 0 }, uIn: { value: (o.inpx ?? 1.5) * G }, uY: { value: 0 }, uGroundY: { value: 0 },
    uLo: { value: o.lo ?? 0 }, uHi: { value: o.hi ?? 1 }, uFoot: { value: o.foot ?? 0.3 }, uRefl: { value: o.refl ?? 0.02 }, uBounce: { value: o.bounce ?? 0.1 }, uLip: { value: o.lip ?? 0 },
    uSlot: { value: new THREE.Vector4(...(o.slot || [1e6, 1e6, -1e6, -1e6])) }, uSlotLo: { value: o.slotLo ?? 0 }, uSlotFoot: { value: o.slotFoot ?? 0.4 }, uSlotLip: { value: o.slotLip ?? 0 } };
  return new THREE.ShaderMaterial({ uniforms: u, vertexShader: VS_N,
    fragmentShader: 'varying vec3 vW, vN; uniform float uK, uWhite, uIn, uY, uGroundY, uLo, uHi, uFoot, uRefl, uBounce, uLip, uSlotLo, uSlotFoot, uSlotLip; uniform vec4 uSlot;' + STILL + `
    void main(){ vec3 n = normalize(vN); float up = clamp(n.y, 0.0, 1.0);
      vec3 exactC = stillAt(vW.xz, uWhite);
      vec2 inw = -n.xz / max(length(n.xz), 1e-4);
      vec3 edgeC = (stillAt(vW.xz + inw * uIn * 0.5, uWhite) + stillAt(vW.xz + inw * uIn, uWhite) + stillAt(vW.xz + inw * uIn * 1.5, uWhite)) / 3.0;
      float wallK = 1.0 - smoothstep(0.2, 0.8, up);
      float slot = step(uSlot.x, vW.x) * step(vW.x, uSlot.z) * step(uSlot.y, vW.z) * step(vW.z, uSlot.w);
      float lo = mix(uLo, uSlotLo, slot), h = clamp(((vW.y - uY) / uK - lo) / (uHi - lo), 0.0, 1.0);
      vec3 lit = mix(exactC, edgeC, wallK) * mix(1.0, mix(mix(uFoot, uSlotFoot, slot), 1.0, h * h), wallK);
      vec3 V = normalize(vW - cameraPosition), R = reflect(V, n);
      vec2 hit = vW.xz + R.xz * (max(vW.y - uGroundY, 0.0) / max(-R.y, 0.08));
      lit += mix(uBounce * (1.0 - slot) * stillAt(hit, 0.0), vec3(uRefl * envL(R, 3.0)), smoothstep(-0.08, 0.12, R.y));
      float s1 = sin(3.14159265 * up); lit += mix(uLip, uSlotLip, slot) * s1 * s1;
      gl_FragColor = vec4(mix(exactC, lit, uF), 1.0); }` });
}
// a rectangle with iOS's continuous corners (a superellipse of side a, exponent n on each), from still px; grown by g px
function outline(x0, y0, x1, y1, a, n, g = 0, per = 44) {
  const pts = [], c = (cx, cy, sx, sy, rev) => { for (let i = 0; i <= per; i++) { const th = (rev ? per - i : i) / per * Math.PI / 2, u = Math.cos(th) ** (2 / n), v = Math.sin(th) ** (2 / n); pts.push([cx + sx * a * (1 - u), cy + sy * a * (1 - v)]); } };
  c(x0, y0, 1, 1, false); c(x1, y0, -1, 1, true); c(x1, y1, -1, -1, false); c(x0, y1, 1, -1, true);
  const N = pts.length, out = pts.map((p, i) => { const q = pts[(i + 1) % N], r = pts[(i - 1 + N) % N]; let tx = q[0] - r[0], ty = q[1] - r[1]; const l = Math.hypot(tx, ty) || 1; return [p[0] + g * ty / l, p[1] - g * tx / l]; });
  // long straight sides are cut into short pieces: the engine drops very long, thin bevel triangles
  const cut = []; out.forEach((p, i) => { const q = out[(i + 1) % N], d = Math.hypot(q[0] - p[0], q[1] - p[1]), k = Math.max(1, Math.ceil(d / 60)); for (let j = 0; j < k; j++) cut.push([p[0] + (q[0] - p[0]) * j / k, p[1] + (q[1] - p[1]) * j / k]); });
  const s = new THREE.Shape(); cut.forEach((p, i) => i ? s.lineTo(wx(p[0]), -wz(p[1])) : s.moveTo(wx(p[0]), -wz(p[1]))); s.closePath(); return s;
}
const holed = (outer, hole) => { outer.holes.push(new THREE.Path(hole.getPoints(1))); return outer; };
const lay = (shapes, mat, y, curve = 1) => K.lift(E.flat(E.cleanShapes(shapes, curve), mat, 1), y);
const traced = d => E.pathShapes(E.svgCommands(d, 660 - SW / 2 * G * 100, 1434 - SHT / 2 * G * 100, G * 100));
const decal = m => { m.polygonOffset = true; m.polygonOffsetFactor = -4; m.polygonOffsetUnits = -24; return m; };   // ink on a face: it wins the depth test at any distance

const TH = 0.14, BEV = 0.03, SOCK = 0.045, PH = 0.11, CL = 1.2, CB = 0.022;    // tile, its bevel, slot depth, chip, clearance (px), chip bevel
const c = meta.card, p = meta.pill;
const ccx = wx((c.x0 + c.x1) / 2), ccz = wz((c.y0 + c.y1) / 2), cw = (c.x1 - c.x0) * G, ch = (c.y1 - c.y0) * G;
const pcx = wx((p.x0 + p.x1) / 2), pcz = wz((p.y0 + p.y1) / 2), pw = (p.x1 - p.x0) * G, ph = (p.y1 - p.y0) * G, pr = p.a / 1.25 * G;
const floorY = TH - SOCK;

const scene = new THREE.Scene();
// the screen: the recorded still
const cardSh = E.shadowUniforms(), chipSh = E.shadowUniforms();
const screen = new THREE.Mesh(new THREE.PlaneGeometry(80, 110).rotateX(-Math.PI / 2), realMat({ refl: 0.010, shadow: cardSh })); screen.frustumCulled = false; scene.add(screen);
E.setCasters(cardSh, [{ cx: ccx, cz: ccz, hx: cw / 2, hz: ch / 2, r: c.a / 1.6 * G, layers: [[0.40, 0.045, -0.015, 0.04], [0.30, 0.32, -0.09, 0.20], [0, 1, 0, 0]] }]);

// the card: a tile with the slot cut into it
const card = new THREE.Group(); scene.add(card);
const slotBox = [wx(p.x0 - 8), wz(p.y0 - 8), wx(p.x1 + 8), wz(p.y1 + 8)];
const tileSide = sideMat({ inpx: 1.5, lo: 0, hi: TH - BEV, foot: 0.30, refl: 0.03, bounce: 0.12, lip: 0, slot: slotBox, slotLo: floorY, slotFoot: 0.34, slotLip: 0.085 });
const slotShape = () => outline(p.x0, p.y0, p.x1, p.y1, p.a, p.n, CL);
card.add(E.pieceMesh([holed(outline(c.x0, c.y0, c.x1, c.y1, c.a, c.n), slotShape())], TH, null, { bevel: BEV, seg: 8, curve: 1, capMat: realMat({ refl: 0.018, shadow: chipSh }), sideMat: tileSide }));
// the slot's floor, and on it the dash the app shows until a platform is posted
card.add(lay([slotShape()], realMat({ gain: 0.70, shadow: chipSh }), floorY));
card.add(lay([E.rrShape(52 * G, 8 * G, 4 * G, pcx, -pcz)], decal(realMat({ white: 0.55, gain: 0.85, shadow: chipSh })), floorY + 0.002, 12));
// the label: the app's own letter shapes, in its own soft white
card.add(K.lift(E.flat(traced(meta.label.d), decal(realMat({ white: meta.label.alpha, refl: 0.018, shadow: chipSh }))), TH + 0.002));

// the chip: the posted platform
const chip = new THREE.Group(); card.add(chip);
const chipSide = sideMat({ white: p.alpha, inpx: 2.0, lo: 0, hi: PH - CB, foot: 0.38, refl: 0.05, bounce: 0.06, lip: 0.055 });
chip.add(E.pieceMesh([outline(p.x0, p.y0, p.x1, p.y1, p.a, p.n)], PH, null, { bevel: CB, seg: 8, curve: 1, capMat: realMat({ white: p.alpha, refl: 0.03 }), sideMat: chipSide }));
chip.add(K.lift(E.flat(traced(meta.digits.d), decal(realMat({ white: 1, refl: 0 }))), PH + 0.002));
const glint = K.glintPlane(pw, ph, pr, 0.16); glint.position.set(pcx, PH + 0.004, pcz); chip.add(glint);
function setChip(h) {
  chip.position.y = floorY + h; chip.visible = h < 30;
  const s = Math.max(0, h);
  E.setCasters(chipSh, [{ cx: pcx, cz: pcz, hx: pw / 2, hz: ph / 2, r: pr,
    layers: [[0.50 / (1 + 10 * s), 0.014 + 0.45 * s, -0.004 - 0.41 * s, 0.008 + 0.41 * s], [0.26 / (1 + 1.2 * s), 0.07 + 0.35 * s, -0.035 - 0.41 * s, 0.055 + 0.41 * s], [0, 1, 0, 0]] }]);
}

export const DURATION = 4.7;
const T = { drop: 0.5, land: 1.1, pull0: 2.0, pull1: 4.3 };
const sock = [pcx, TH + PH - SOCK, pcz];
const Q = new URLSearchParams(location.search), qn = (k, d) => Q.has(k) ? +Q.get(k) : d;
const PA = K.aim({ t: sock.slice(), e: qn('e', 48), a: qn('a', 8), s: qn('s', 188), vfov: 10, R: qn('R', 0.22) }, sock, [qn('fx', 0.55) * W, qn('fy', 0.64) * H]);
const PB = { t: [0, 0, 0], e: 90, a: 0, s: W / 13.2, vfov: 10, R: 0.02 };
const sm = x => x * x * (3 - 2 * x);

let sampleK = null;                                                     // which sample of a frame is being drawn (null: none)
export function setSample(k) { sampleK = k; }
export function stateAt(t) {
  // the chip drops from above the frame and seats dead
  setChip(t < T.drop ? 40 : 10.5 * (1 - E.spring(t - T.drop, 0.42, 1)));
  // the card takes the landing: sinks a little, comes back with one small overshoot
  const hit = T.land - 0.05, dn = E.seg(t, hit, hit + 0.07), back = E.spring(t - (hit + 0.07), 0.34, 0.62);
  card.position.y = -0.03 * (t < hit + 0.07 ? sm(dn) : 1 - back);
  const gl = E.seg(t, T.land + 0.12, T.land + 0.80); glint.material.uniforms.uP.value = E.lerp(-1.6, 1.6, E.GLIDE(gl)); glint.material.uniforms.uI.value = 0.10 * Math.sin(Math.PI * gl);
  // camera: rest on the slot, then one pull-back until the screen fills the frame as the recording shows it
  const u = E.PULL(E.seg(t, T.pull0, T.pull1));
  // from far above the pieces' height no longer shows; they go flat there, so the last frame has no parallax
  const k = 1 - 0.98 * sm(E.seg(u, 0.80, 0.985)); card.scale.y = k; uK.value = k;
  const pose = K.mixPose(PA, PB, u);
  pose.s *= 1 + 0.012 * E.seg(t, 0, T.pull0) * (1 - u);
  pose.f = K.mix3(sock, [0, 0, 0], u);
  // The falling chip is kept out of the lens blur: with each sample it moves with the lens by the share that holds its
  // image still. Seen through the open lens, a fast fall needs thousands of samples to come out smooth (256 gave a fine
  // hatching, each sample being a sharp copy at its own place); the fall's own motion blur is what the eye reads.
  chip.position.x = 0; chip.position.z = 0;
  if (sampleK != null && t < T.land + 0.3) {
    const F = E.frameOf(pose), [lx, ly] = E.lensSample(sampleK);
    const z = new THREE.Vector3(pcx, card.position.y + (chip.position.y + PH / 2) * k, pcz).sub(F.pos).dot(F.fwd), share = 1 - z / F.df;
    const o = F.right.clone().multiplyScalar(lx * F.R * share).addScaledVector(F.up, ly * F.R * share);
    chip.position.x = o.x; chip.position.z = o.z; chip.position.y += o.y / k;
  }
  tileSide.uniforms.uY.value = card.position.y; chipSide.uniforms.uY.value = card.position.y + k * chip.position.y; chipSide.uniforms.uGroundY.value = card.position.y + k * TH;
  uF.value = 1 - sm(E.seg(u, 0.30, 0.94));
  const moving = (t > T.drop - 0.02 && t < T.land + 0.25) || (t > T.pull0 && t < T.pull1);
  return { scene, pose, N: u < 0.6 ? 64 : 48, blur: moving, vignette: 0.03 * uF.value };
}
export function drawCaptions() { return false; }
const hw = 6.6, hl = LEN / 2;
export const anchors = { sock, cardBR: [wx(c.x1), TH, wz(c.y1)], cardTR: [wx(c.x1), TH, wz(c.y0)], label: [wx(meta.label.box[0]), TH, wz(meta.label.box[1])],
  tl: [-hw, 0, -hl], tr: [hw, 0, -hl], bl: [-hw, 0, hl], br: [hw, 0, hl], rMid: [hw, 0, pcz], rFar: [hw, 0, pcz - 8], rNear: [hw, 0, pcz + 4], lMid: [-hw, 0, pcz], bMid: [pcx, 0, hl] };
