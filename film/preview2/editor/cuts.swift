// The three options for the second preview, cut from real takes. Run: ./opts <A|B|C|all> [web]
import Foundation

let TK = "/Users/grigorgrigoryan/Documents/Personal/TrainTimes-film/film/takes/"
let takeB = Take(TK + "testB_TimelineAndBell.mov")
let takeC = Take(TK + "testC_DetailsBoardRide.mov")
let takeD = Take(TK + "testD_RideToYourStop.mov")
let takeL = Take(TK + "testL_LockScreen.mov")
let takeM = Take(TK + "testM_LockScreenArrival.mov")
let takeN = Take(TK + "testN_RideSteps.mov")

let K = 2.2045   // output px per point at zoom 1
let INTRO = Ease(x1: 0.45, y1: 0.05, x2: 0.1, y2: 1)
let PUSH = Ease(x1: 0.32, y1: 0.72, x2: 0, y2: 1)

func cam(_ x: Double, _ y: Double, _ z: Double) -> Cam { Cam(x: x, y: y, zoom: z) }

/// A macro open: the camera's zoom follows its keys; the point P stays at the frame's centre until 2x, then glides to where
/// the end camera puts it. Depth of field falls off to nothing at 1.3x, the tilt to flat at 2x. Only up to `until`.
func macro(_ px: Double, _ py: Double, zStart: Double, end: Cam, until: Double, blur: Double = 18, tilt: Double = 6,
           yaw: Double = 0, sharpPt: Double = 44) -> (Double, inout Cam) -> Void {
    return { t, c in
        guard t < until else { return }
        let z = c.zoom
        let ex = OUT_W / 2 + (px - end.x) * K * end.zoom, ey = OUT_H / 2 + (py - end.y) * K * end.zoom
        let w = Ease.inOut(clamp01((2.0 - z) / (2.0 - end.zoom)))
        let dx = lerp(OUT_W / 2, ex, w), dy = lerp(OUT_H / 2, ey, w)
        c.x = px - (dx - OUT_W / 2) / (K * z); c.y = py - (dy - OUT_H / 2) / (K * z)
        c.blur = blur * clamp01((z - 1.3) / (zStart - 1.3))
        let tw = clamp01((z - 2.0) / (zStart - 2.0))
        c.tilt = tilt * tw; c.yaw = yaw * tw
        c.fpx = px; c.fpy = py
        c.focus = max(140, 1.2 * sharpPt * K * z)
    }
}

// Whole-screen in-app frame: 1.06x keeps the status bar out and every edge of the UI in (reviewers: never crop the UI).
let APP = cam(198, 461, 1.06)
let APP2 = cam(198, 461, 1.066)

// MARK: A · Start to stop (the Lock Screen card)

func optionA() -> Film {
    let endA1 = cam(201, 437, 1.0)
    var a1 = Shot(take: takeL, start: 0, end: 2.6, time: [(0, 21.0), (2.6, 23.6)], cam: [
        CamKey(t: 0, cam: cam(344, 710, 3.6)),
        CamKey(t: 2.2, cam: endA1, ease: INTRO),
        CamKey(t: 2.6, cam: cam(201, 438, 1.003), ease: .linear)])
    a1.adjust = macro(344, 710, zStart: 3.6, end: endA1, until: 2.2, sharpPt: 40)
    let a2 = Shot(take: takeL, start: 2.6, end: 5.4, time: [(2.6, 69.2), (5.4, 72.0)], cam: [
        CamKey(t: 2.6, cam: cam(201, 460, 1.06)), CamKey(t: 5.4, cam: cam(201, 461, 1.066), ease: .linear)])
    var a3 = Shot(take: takeC, start: 5.4, end: 8.6, time: [(5.4, 24.4), (8.6, 27.6)], cam: [
        CamKey(t: 5.4, cam: APP), CamKey(t: 8.6, cam: APP2, ease: .linear)])
    a3.minTop = 48
    let a4 = Shot(take: takeL, start: 8.6, end: 12.2, time: [(8.6, 88.8), (12.2, 94.2)], cam: [
        CamKey(t: 8.6, cam: cam(201, 437, 1.0)), CamKey(t: 12.2, cam: cam(201, 452, 1.04), ease: .linear)])
    let a5 = Shot(take: takeM, start: 12.2, end: 20.8, time: [(12.2, 103.5), (16.4, 107.7), (17.4, 114.9), (20.8, 118.3)], cam: [
        CamKey(t: 12.2, cam: cam(201, 437, 1.0)), CamKey(t: 16.8, cam: cam(201, 445, 1.02), ease: .linear),
        CamKey(t: 17.7, cam: cam(201, 470, 1.06), ease: PUSH), CamKey(t: 20.8, cam: cam(201, 468, 1.07), ease: .linear)])
    return Film(name: "A", duration: 20.8, shots: [a1, a2, a3, a4, a5],
        captions: [
            Caption(text: "Your platform, at a glance.", t0: 1.0, t1: 5.1, y: 1150, style: .light, left: 66),
            Caption(text: "Then it rides with you.", t0: 9.0, t1: 12.05, y: 1130, style: .light, left: 66),
            Caption(text: "Right to your stop.", t0: 17.4, t1: 20.7, y: 1150, style: .light, left: 66),
        ],
        touches: [Touch(t: 7.55, x: 234, y: 822, shot: 2)],
        sweeps: [Sweep(t0: 0.15, dur: 0.6, angle: 20, width: 130, alpha: 0.12)])
}

// MARK: B · Platform 3 (the station moment, in the app)

func optionB() -> Film {
    var b1 = Shot(take: takeC, start: 0, end: 7.4, time: [(0, 20.6), (0.4, 20.6), (7.4, 27.6)], cam: [
        CamKey(t: 0, cam: cam(334, 214, 3.6)),
        CamKey(t: 2.3, cam: APP, ease: INTRO),
        CamKey(t: 7.4, cam: APP2, ease: .linear)])
    b1.adjust = macro(334, 214, zStart: 3.6, end: APP, until: 2.3, sharpPt: 40)
    b1.minTop = 48
    // The ride, sped up (nearest frame): the train passes Exhibition, Mimico and Long Branch, then Port Credit.
    var b2 = Shot(take: takeN, start: 7.4, end: 11.4, time: [(7.4, 29.0), (8.0, 35.0), (10.8, 284.0), (11.4, 290.0)], cam: [
        CamKey(t: 7.4, cam: APP), CamKey(t: 11.4, cam: APP2, ease: .linear)])
    b2.minTop = 48
    var b3 = Shot(take: takeD, start: 11.4, end: 18.6,
        time: [(11.4, 12.0), (12.9, 104.0), (14.9, 108.4), (15.6, 114.6), (18.6, 117.6)], cam: [
        CamKey(t: 11.4, cam: APP), CamKey(t: 18.6, cam: APP2, ease: .linear)])
    b3.minTop = 48
    return Film(name: "B", duration: 18.6, shots: [b1, b2, b3],
        captions: [
            Caption(text: "Know when to board.", t0: 1.8, t1: 4.5, y: CBY, style: .dark, left: CBX),
            Caption(text: "Get on. Tap once.", t0: 4.8, t1: 6.55, y: CBY, style: .dark, left: CBX),
            Caption(text: "It follows every stop.", t0: 7.7, t1: 11.2, y: CBY2, style: .dark, left: CBX),
            Caption(text: "And knows yours.", t0: 14.4, t1: 18.5, y: CBY3, style: .dark, left: CBX),
        ],
        touches: [Touch(t: 6.35, x: 234, y: 822, shot: 0)],
        sweeps: [Sweep(t0: 0.15, dur: 0.6, angle: 20, width: 130, alpha: 0.12)])
}

// MARK: C · Before you ask (the daily train)

func optionC() -> Film {
    // A macro on the bell, pulled back to the whole timeline; the bell is tapped at 1.9 s.
    var c1 = Shot(take: takeB, start: 0, end: 11.0,
        time: [(0, 20.72), (2.6, 23.32), (3.6, 26.2), (5.4, 28.0), (7.4, 30.0), (8.0, 33.9), (11.0, 36.9)], cam: [
        CamKey(t: 0, cam: cam(358, 430, 3.4)),
        CamKey(t: 1.7, cam: APP, ease: INTRO),
        CamKey(t: 11.0, cam: APP2, ease: .linear)])
    c1.adjust = macro(358, 430, zStart: 3.4, end: APP, until: 1.7, sharpPt: 30)
    c1.minTop = 48
    // Straight to 5:04: the card is there before the rider opens the app (the 4:56 shot is out: it ran time backwards).
    let c2 = Shot(take: takeL, start: 11.0, end: 15.6, time: [(11.0, 69.2), (15.6, 73.8)], cam: [
        CamKey(t: 11.0, cam: cam(201, 437, 1.0)), CamKey(t: 15.6, cam: cam(201, 460, 1.06), ease: .inOut)])
    return Film(name: "C", duration: 15.6, shots: [c1, c2],
        captions: [
            Caption(text: "One tap. Your train.", t0: 2.3, t1: 4.55, y: CCY, style: .dark, left: CCX),
            Caption(text: "Every weekday.", t0: 5.0, t1: 8.7, y: CCY, style: .dark, left: CCX),
            Caption(text: "Before you ask.", t0: 11.3, t1: 15.5, y: 1150, style: .light, left: 66),
        ],
        touches: [Touch(t: 1.9, x: 358, y: 430, shot: 0), Touch(t: 4.65, x: 303.7, y: 753, shot: 0), Touch(t: 8.4, x: 352, y: 693, shot: 0)],
        sweeps: [Sweep(t0: 0.15, dur: 0.6, angle: 20, width: 130, alpha: 0.12)])
}

// Caption places, in output px, for the 1.06x in-app frame (px = 443 + (x - 198) * 2.3368, py = 960 + (y - 461) * 2.3368).
let CBX = 443 + (34 - 198) * 2.3368, CBY = 960 + (668 - 461) * 2.3368
let CBY2 = 960 + (690 - 461) * 2.3368, CBY3 = 960 + (700 - 461) * 2.3368
let CCX = 443 + (98 - 198) * 2.3368, CCY = 960 + (338 - 461) * 2.3368

let which = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "all"
let web = CommandLine.arguments.contains("web")
let outDir = URL(fileURLWithPath: CommandLine.arguments.count > 2 && !web ? CommandLine.arguments[2] : "out")
try? FileManager.default.createDirectory(at: outDir, withIntermediateDirectories: true)
let stillDir = URL(fileURLWithPath: "stills")
try? FileManager.default.createDirectory(at: stillDir, withIntermediateDirectories: true)
let films: [String: () -> Film] = ["A": optionA, "B": optionB, "C": optionC]
for key in ["A", "B", "C"] where which == "all" || which == key {
    var film = films[key]!()
    let stills = stride(from: 0.0, to: film.duration, by: 0.5).map { $0 }
    let name = web ? "option-\(key)-web.mp4" : "option-\(key).mp4"
    try render(&film, to: outDir.appendingPathComponent(name), bitrate: web ? 5_000_000 : 11_000_000,
               stills: web ? [] : stills, stillDir: web ? nil : stillDir)
    print("wrote \(name)")
}
