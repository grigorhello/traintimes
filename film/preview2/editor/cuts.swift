// The three options for the second preview, cut from real takes. Run: ./opts <A|B|C|all> [web]
import Foundation
import CoreImage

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

// The 4:56 Lock Screen as the take's own lossless screenshot (the cloud's 3D opening is built from the same file), and the
// card drawn again by the app at 16 px a point, lined up with it (FilmPlateTests; top-left at 14, 644 pt, 374 pt wide).
let stillL = CIImage(contentsOf: URL(fileURLWithPath: TK + "shots/L-departure.png"))!
let plateL = CIImage(contentsOf: URL(fileURLWithPath: TK + "plates/render/departure-9min@16x.png"))!

/// The body starts here: the macro has ended and the whole Lock Screen stands at zoom 1.0.
let A_BODY = 2.2

func optionA() -> Film {
    let endA1 = cam(201, 437, 1.0)
    // 0-2.2 macro on the platform pair, pulled back to the whole screen; 2.2-2.7 held still, no caption; cut at 3.4.
    var a1 = Shot(take: takeL, start: 0, end: 3.4, time: [(0, 0)], cam: [
        CamKey(t: 0, cam: cam(334, 710, 3.6)),
        CamKey(t: A_BODY, cam: endA1, ease: INTRO)])
    a1.still = stillL
    a1.adjust = macro(334, 710, zStart: 3.6, end: endA1, until: A_BODY, sharpPt: 40)
    a1.plate = Plate(image: plateL, scale: 16, x: 14, y: 644)
    // 5:04, Boarding, 1 min (a stretch of the take with no Control Centre hint changing at the top).
    let a2 = Shot(take: takeL, start: 3.4, end: 6.0, time: [(3.4, 73.4), (6.0, 75.6)], cam: [
        CamKey(t: 3.4, cam: cam(201, 460, 1.06)), CamKey(t: 6.0, cam: cam(201, 461, 1.066), ease: .linear)])
    // In the app: 1 min, Boarding now; "I'm on board" lifts at 8.15 (take 28.57); the ride sheet follows.
    var a3 = Shot(take: takeC, start: 6.0, end: 9.2, time: [(6.0, 26.42), (9.2, 29.62)], cam: [
        CamKey(t: 6.0, cam: APP), CamKey(t: 9.2, cam: APP2, ease: .linear)])
    a3.minTop = 48
    // On the ride: 5:07, Clarkson in 34 min. Lock Screen frames stay below the status bar (1.06x and up).
    let a4 = Shot(take: takeL, start: 9.2, end: 12.8, time: [(9.2, 93.4), (12.8, 95.5)], cam: [
        CamKey(t: 9.2, cam: cam(201, 460, 1.06)), CamKey(t: 12.8, cam: cam(201, 462, 1.09), ease: .linear)])
    // The arrival: 5:39 2 min, then (sped up) 5:40 Arriving 1 min, then 5:41 This is Clarkson, Now (take 125.75). The
    // recording holds a half-drawn "1" from 125.83 to 126.17 (no frames came during the clock's turn): passed in 2 frames.
    let a5 = Shot(take: takeM, start: 12.8, end: 21.4, time: [(12.8, 112.9), (16.9, 117.0), (17.9, 125.3), (18.43, 125.83), (18.5, 126.17), (21.4, 129.07)], cam: [
        CamKey(t: 12.8, cam: cam(201, 460, 1.06)), CamKey(t: 17.3, cam: cam(201, 460, 1.07), ease: .linear),
        CamKey(t: 18.2, cam: cam(201, 462, 1.11), ease: PUSH), CamKey(t: 21.4, cam: cam(201, 462, 1.115), ease: .linear)])
    return Film(name: "A", duration: 21.4, shots: [a1, a2, a3, a4, a5],
        captions: [
            Caption(text: "Your platform, at a glance.", t0: 2.7, t1: 5.9, y: 1150, style: .light, left: 66),
            Caption(text: "Then it rides with you.", t0: 9.6, t1: 12.65, y: 1130, style: .light, left: 66),
            Caption(text: "Right to your stop.", t0: 17.8, t1: 21.3, y: 1150, style: .light, left: 66),
        ],
        touches: [Touch(t: 8.15, x: 234, y: 822, shot: 2)],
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

let FINAL = URL(fileURLWithPath: "/Users/grigorgrigoryan/Documents/Personal/TrainTimes-film/film/preview2/final")
if CommandLine.arguments.count > 1, ["body", "full"].contains(CommandLine.arguments[1]) {
    try FileManager.default.createDirectory(at: FINAL, withIntermediateDirectories: true)
    var film = optionA()
    if CommandLine.arguments[1] == "body" {
        // The film from A_BODY to the end; its frame 0 saved exactly as rendered.
        try render(&film, to: FINAL.appendingPathComponent("A-body.mp4"), bitrate: 41_000_000, from: A_BODY,
                   frameStills: [0: FINAL.appendingPathComponent("A-body-first.png")])
        print("wrote A-body.mp4")
    } else {
        try render(&film, to: FINAL.appendingPathComponent("A-recorded-opening.mp4"), bitrate: 34_000_000)
        print("wrote A-recorded-opening.mp4")
    }
    exit(0)
}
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
