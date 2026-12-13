// The preview renderer: real screen recordings in, an 886 x 1920, 30 fps H.264 film out.
// Everything is drawn from the takes' own frames: camera moves (push-in, pull-back, tilt), depth of field,
// a light sweep, touch marks and captions. Specs live in options.swift.
import AVFoundation
import AppKit
import CoreImage
import CoreImage.CIFilterBuiltins
import CoreText

let OUT_W = 886.0, OUT_H = 1920.0, FPS = 30.0
let SRC_W = 1206.0, SRC_H = 2622.0, PT = 3.0
let BASE = OUT_W / SRC_W
let sRGB = CGColorSpace(name: CGColorSpace.sRGB)!

// MARK: easing

struct Ease {
    let x1, y1, x2, y2: Double
    static let linear = Ease(x1: 0, y1: 0, x2: 1, y2: 1)
    static let inOut = Ease(x1: 0.42, y1: 0, x2: 0.58, y2: 1)
    static let keynote = Ease(x1: 0.65, y1: 0, x2: 0.35, y2: 1)      // slow start, long settle
    static let settle = Ease(x1: 0.16, y1: 1, x2: 0.3, y2: 1)        // fast then a long glide (expo out)
    static let lift = Ease(x1: 0.4, y1: 0, x2: 0.2, y2: 1)
    func bx(_ u: Double) -> Double { 3 * x1 * u * (1 - u) * (1 - u) + 3 * x2 * u * u * (1 - u) + u * u * u }
    func by(_ u: Double) -> Double { 3 * y1 * u * (1 - u) * (1 - u) + 3 * y2 * u * u * (1 - u) + u * u * u }
    func callAsFunction(_ t: Double) -> Double {
        if t <= 0 { return 0 }
        if t >= 1 { return 1 }
        var lo = 0.0, hi = 1.0, u = t
        for _ in 0..<40 {
            let x = bx(u)
            if abs(x - t) < 1e-6 { break }
            if x < t { lo = u } else { hi = u }
            u = (lo + hi) / 2
        }
        return by(u)
    }
}

func lerp(_ a: Double, _ b: Double, _ u: Double) -> Double { a + (b - a) * u }
func clamp01(_ v: Double) -> Double { max(0, min(1, v)) }
func ramp(_ t: Double, _ t0: Double, _ t1: Double, _ e: Ease = .inOut) -> Double { e(clamp01((t - t0) / (t1 - t0))) }

// MARK: camera

/// Where the camera looks, in the take's own points (top-left origin, 402 x 874), and how.
struct Cam {
    var x: Double = 201, y: Double = 437      // the point at the frame's centre
    var zoom: Double = 1                      // 1 = the screen's width fills the frame
    var blur: Double = 0                      // depth of field: blur (output px) outside the focus
    var focus: Double = 260                   // radius (output px) of the sharp area around the focus point
    var fx: Double = OUT_W / 2, fy: Double = OUT_H / 2   // focus point, output px, top-left origin
    var tilt: Double = 0                      // degrees, about the horizontal axis (top leans away when > 0)
    var yaw: Double = 0                       // degrees, about the vertical axis
    var dim: Double = 0                       // 0...1 darkening outside the focus (macro falloff)
    var fpx: Double? = nil, fpy: Double? = nil  // focus on this take point (overrides fx, fy once the camera is final)
}

struct CamKey { var t: Double; var cam: Cam; var ease: Ease = .keynote }

func camAt(_ keys: [CamKey], _ t: Double) -> Cam {
    guard let first = keys.first else { return Cam() }
    if t <= first.t { return first.cam }
    for i in 1..<keys.count where t < keys[i].t {
        let a = keys[i - 1], b = keys[i]
        let u = b.ease((t - a.t) / (b.t - a.t))
        var c = Cam()
        c.x = lerp(a.cam.x, b.cam.x, u); c.y = lerp(a.cam.y, b.cam.y, u)
        c.zoom = exp(lerp(log(a.cam.zoom), log(b.cam.zoom), u))
        c.blur = lerp(a.cam.blur, b.cam.blur, u); c.focus = lerp(a.cam.focus, b.cam.focus, u)
        c.fx = lerp(a.cam.fx, b.cam.fx, u); c.fy = lerp(a.cam.fy, b.cam.fy, u)
        c.tilt = lerp(a.cam.tilt, b.cam.tilt, u); c.yaw = lerp(a.cam.yaw, b.cam.yaw, u)
        c.dim = lerp(a.cam.dim, b.cam.dim, u)
        return c
    }
    return keys.last!.cam
}

// MARK: frames of a take

final class Take {
    let url: URL
    init(_ path: String) { url = URL(fileURLWithPath: path) }
}

/// Reads a take forward from a time and hands out the frame showing at each later time.
final class FrameReader {
    let reader: AVAssetReader
    let output: AVAssetReaderTrackOutput
    var current: (t: Double, image: CIImage)?
    var next: (t: Double, image: CIImage)?
    var done = false

    init(_ take: Take, from: Double) throws {
        let asset = AVURLAsset(url: take.url)
        let track = asset.tracks(withMediaType: .video)[0]
        reader = try AVAssetReader(asset: asset)
        reader.timeRange = CMTimeRange(start: CMTime(seconds: max(0, from - 1), preferredTimescale: 600), duration: .positiveInfinity)
        output = AVAssetReaderTrackOutput(track: track, outputSettings: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA])
        output.alwaysCopiesSampleData = false
        reader.add(output)
        reader.startReading()
    }

    private func pull() -> (Double, CIImage)? {
        guard !done, let sb = output.copyNextSampleBuffer(), let pb = CMSampleBufferGetImageBuffer(sb) else { done = true; return nil }
        let t = CMSampleBufferGetPresentationTimeStamp(sb).seconds
        // Copy into a CGImage-backed CIImage so the buffer can be recycled.
        let ci = CIImage(cvPixelBuffer: pb, options: [.colorSpace: sRGB])
        return (t, ci)
    }

    func frame(at t: Double) -> CIImage {
        if current == nil { if let f = pull() { current = f } }
        while true {
            if next == nil { if let f = pull() { next = f } }
            guard let n = next, n.t <= t else { break }
            current = n; next = nil
        }
        return current!.image
    }
}

// MARK: shots

struct Shot {
    var take: Take
    var start: Double, end: Double             // film time
    var time: [(Double, Double)]               // film time -> take time, piecewise linear
    var cam: [CamKey]                          // film time
    var fadeIn: Double = 0                     // a dissolve from the shot before, over its first seconds
    var soft: Double = 14                      // defocus (output px) at the middle of that dissolve
    var adjust: ((Double, inout Cam) -> Void)? = nil   // derived camera values (focus follows a point, macro falloff)
    var minTop: Double = 0                     // the frame never shows the screen above this (points): 48 hides the status bar
    var plate: Plate? = nil                    // a sharper drawing of part of the screen, for close-ups
    var still: CIImage? = nil                  // a lossless still of the screen used in place of the take's frames
    var reader: FrameReader? = nil

    func takeTime(_ t: Double) -> Double {
        if t <= time[0].0 { return time[0].1 }
        for i in 1..<time.count where t < time[i].0 {
            let (a0, b0) = time[i - 1], (a1, b1) = time[i]
            return b0 + (b1 - b0) * (t - a0) / (a1 - a0)
        }
        return time.last!.1
    }
}

/// The Lock Screen card drawn again by the app itself at `scale` px a point (FilmPlateTests), lined up with the take. In a
/// close-up it gives the recording back the detail its 3 px a point cannot hold: the picture keeps the recording's own colours
/// and adds only what the sharper drawing has above the recording's resolution (the drawing at the output scale, minus the
/// same drawing taken down to 3 px a point and scaled up the way the recording is). Full from `full`x, none below `off`x.
struct Plate {
    var image: CIImage
    var scale: Double
    var x: Double, y: Double                   // the drawing's top-left, take points
    var bg = CIColor(red: 0.16, green: 0.20, blue: 0.24)
    var full = 1.5, off = 1.2
}

let detailKernel = CIColorKernel(source: """
kernel vec4 addDetail(__sample r, __sample a, __sample b, float w) {
    if (a.a < 0.999 || b.a < 0.999) return r;
    return vec4(r.rgb + w * (a.rgb - b.rgb), r.a);
}
""")!

/// `img` is the recording already scaled by `s` and moved by (`dx`, `dy`).
func addPlateDetail(_ img: CIImage, _ p: Plate, s: Double, dx: Double, dy: Double, weight: Double) -> CIImage {
    let hPt = p.image.extent.height / p.scale
    let m = 24 * p.scale
    let opaque = p.image.composited(over: CIImage(color: p.bg)).cropped(to: p.image.extent.insetBy(dx: -m, dy: -m))
    let bx = p.x * PT, by = SRC_H - (p.y + hPt) * PT          // the drawing's bottom-left, take pixels
    func lanczos(_ i: CIImage, _ k: Double) -> CIImage {
        i.applyingFilter("CILanczosScaleTransform", parameters: [kCIInputScaleKey: k, kCIInputAspectRatioKey: 1.0])
    }
    let low = lanczos(lanczos(opaque, PT / p.scale).transformed(by: CGAffineTransform(translationX: bx, y: by)), s)
        .transformed(by: CGAffineTransform(translationX: dx, y: dy))
    let sharp = lanczos(opaque, s * PT / p.scale)
        .transformed(by: CGAffineTransform(translationX: bx * s + dx, y: by * s + dy))
    return detailKernel.apply(extent: img.extent, arguments: [img, sharp, low, weight])!
}

// MARK: overlays

enum CaptionStyle { case light, dark }

struct Caption {
    var text: String
    var sub: String? = nil
    var t0: Double, t1: Double
    var y: Double                               // the caption block's top, output px
    var style: CaptionStyle = .dark
    var size: Double = 64
    var plate: Bool = false                     // a soft frosted plate behind the words
    var left: Double? = 64                      // flush left at this x (output px); nil centres
}

struct Touch { var t: Double; var x: Double; var y: Double; var shot: Int }   // t = the moment the finger lifts; x, y in take points

struct Sweep { var t0: Double; var dur: Double; var angle: Double = 24; var width: Double = 380; var alpha: Double = 0.22 }

struct Film {
    var name: String
    var duration: Double
    var shots: [Shot]
    var captions: [Caption] = []
    var touches: [Touch] = []
    var sweeps: [Sweep] = []
    var background = CIColor(red: 0, green: 0, blue: 0)
}

// MARK: drawing helpers

let ciContext = CIContext(options: [.workingColorSpace: sRGB, .outputColorSpace: sRGB, .cacheIntermediates: false])

func cgImage(width: Int, height: Int, _ draw: (CGContext) -> Void) -> CIImage {
    let ctx = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0, space: sRGB,
                        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    draw(ctx)
    return CIImage(cgImage: ctx.makeImage()!)
}

var captionCache: [String: CIImage] = [:]

func captionImage(_ c: Caption) -> CIImage {
    let key = "\(c.text)|\(c.sub ?? "")|\(c.style)|\(c.size)|\(c.plate)|\(c.left ?? -1)"
    if let img = captionCache[key] { return img }
    let color: NSColor = c.style == .dark ? NSColor(srgbRed: 0.07, green: 0.07, blue: 0.08, alpha: 1) : .white
    let para = NSMutableParagraphStyle(); para.alignment = c.left == nil ? .center : .left
    para.minimumLineHeight = c.size * 1.0625; para.maximumLineHeight = c.size * 1.0625
    var attrs: [NSAttributedString.Key: Any] = [
        .font: NSFont.systemFont(ofSize: c.size, weight: .semibold), .foregroundColor: color,
        .kern: -0.6, .paragraphStyle: para]
    if c.style == .light {
        let sh = NSShadow(); sh.shadowColor = NSColor(white: 0, alpha: 0.28); sh.shadowBlurRadius = 18; sh.shadowOffset = NSSize(width: 0, height: -2)
        attrs[.shadow] = sh
    }
    let main = NSAttributedString(string: c.text, attributes: attrs)
    var subAttr: NSAttributedString? = nil
    if let s = c.sub {
        subAttr = NSAttributedString(string: s, attributes: [
            .font: NSFont.systemFont(ofSize: c.size * 0.5, weight: .medium),
            .foregroundColor: color.withAlphaComponent(0.62), .kern: 0, .paragraphStyle: para])
    }
    let x0 = c.left ?? 60
    let maxW = OUT_W - x0 - 60
    let mb = main.boundingRect(with: NSSize(width: maxW, height: 1000), options: [.usesLineFragmentOrigin])
    let sb = subAttr?.boundingRect(with: NSSize(width: maxW, height: 1000), options: [.usesLineFragmentOrigin]) ?? .zero
    let gap = subAttr == nil ? 0 : c.size * 0.28
    let padX = c.plate ? 44.0 : 0, padY = c.plate ? 30.0 : 0
    let w = Int(OUT_W), h = Int(ceil(mb.height + gap + sb.height + padY * 2)) + 40
    let img = cgImage(width: w, height: h) { ctx in
        let ns = NSGraphicsContext(cgContext: ctx, flipped: false)
        NSGraphicsContext.saveGraphicsState(); NSGraphicsContext.current = ns
        if c.plate {
            let pw = max(mb.width, sb.width) + padX * 2
            let r = NSRect(x: (OUT_W - pw) / 2, y: 2, width: pw, height: Double(h) - 4)
            (c.style == .dark ? NSColor(white: 1, alpha: 0.72) : NSColor(white: 0, alpha: 0.42)).setFill()
            NSBezierPath(roundedRect: r, xRadius: 36, yRadius: 36).fill()
        }
        let top = Double(h) - 20 - padY
        main.draw(with: NSRect(x: x0, y: top - mb.height, width: maxW, height: mb.height), options: [.usesLineFragmentOrigin])
        if let s = subAttr {
            s.draw(with: NSRect(x: x0, y: top - mb.height - gap - sb.height, width: maxW, height: sb.height), options: [.usesLineFragmentOrigin])
        }
        NSGraphicsContext.restoreGraphicsState()
    }
    captionCache[key] = img
    return img
}

let touchDisc: CIImage = cgImage(width: 160, height: 160) { ctx in
    ctx.setShadow(offset: .zero, blur: 12, color: CGColor(gray: 0, alpha: 0.2))
    ctx.setFillColor(CGColor(gray: 0.42, alpha: 0.30))
    ctx.fillEllipse(in: CGRect(x: 40, y: 40, width: 80, height: 80))
}
let touchRing: CIImage = cgImage(width: 160, height: 160) { ctx in
    ctx.setStrokeColor(CGColor(gray: 1, alpha: 0.55)); ctx.setLineWidth(1.5)
    ctx.strokeEllipse(in: CGRect(x: 40.75, y: 40.75, width: 78.5, height: 78.5))
    ctx.setStrokeColor(CGColor(gray: 0, alpha: 0.12)); ctx.setLineWidth(1)
    ctx.strokeEllipse(in: CGRect(x: 39.5, y: 39.5, width: 81, height: 81))
}

let sweepBand: CIImage = cgImage(width: 1200, height: 64) { ctx in
    let g = CGGradient(colorsSpace: sRGB, colors: [CGColor(gray: 1, alpha: 0), CGColor(gray: 1, alpha: 1), CGColor(gray: 1, alpha: 0)] as CFArray,
                       locations: [0, 0.5, 1])!
    ctx.drawLinearGradient(g, start: CGPoint(x: 0, y: 0), end: CGPoint(x: 1200, y: 0), options: [])
}

func alpha(_ img: CIImage, _ a: Double) -> CIImage {
    img.applyingFilter("CIColorMatrix", parameters: ["inputAVector": CIVector(x: 0, y: 0, z: 0, w: a)])
}

/// Output px (top-left origin) of a take point under a camera.
func project(_ cam: Cam, x: Double, y: Double) -> (Double, Double) {
    let s = cam.zoom
    return (OUT_W / 2 + (x - cam.x) * PT * BASE * s, OUT_H / 2 + (y - cam.y) * PT * BASE * s)
}

// MARK: one shot's picture

/// The camera as drawn: keys, the shot's adjustments, a little overscan while tilted (so no corner goes empty), and kept
/// inside the screen (and below `minTop`), so the frame never shows past the recording's edge.
func effectiveCam(_ shot: Shot, _ t: Double) -> Cam {
    var c = camAt(shot.cam, t)
    shot.adjust?(t, &c)
    c.zoom *= 1 + 0.007 * (abs(c.tilt) + abs(c.yaw))
    let k = PT * BASE * c.zoom
    let halfW = OUT_W / 2 / k, halfH = OUT_H / 2 / k
    let W = SRC_W / PT, H = SRC_H / PT
    // While tilted or blurred, keep a few points clear of the screen's edge too.
    let m = abs(c.tilt) + abs(c.yaw) > 0.01 || c.blur > 0.3 ? 5.0 : 0
    if halfW + m <= W / 2 { c.x = min(max(c.x, halfW + m), W - halfW - m) }
    if halfH <= (H - shot.minTop) / 2 { c.y = min(max(c.y, shot.minTop + halfH), H - halfH) }
    if let x = c.fpx, let y = c.fpy { (c.fx, c.fy) = project(c, x: x, y: y) }
    return c
}

func renderShot(_ shot: inout Shot, _ t: Double, background: CIImage) -> CIImage {
    let src: CIImage
    if let still = shot.still { src = still } else {
        if shot.reader == nil { shot.reader = try! FrameReader(shot.take, from: shot.takeTime(shot.start)) }
        src = shot.reader!.frame(at: shot.takeTime(t))
    }
    let cam = effectiveCam(shot, t)
    let s = BASE * cam.zoom
    // Scale with Lanczos (sharper when pushing in), then put the look point at the frame's centre (CI has a bottom-left origin).
    var img = src.applyingFilter("CILanczosScaleTransform", parameters: [kCIInputScaleKey: s, kCIInputAspectRatioKey: 1.0])
    let cx = cam.x * PT * s, cy = (SRC_H - cam.y * PT) * s
    img = img.transformed(by: CGAffineTransform(translationX: OUT_W / 2 - cx, y: OUT_H / 2 - cy))
    if let p = shot.plate {
        let w = ramp(cam.zoom, p.off, p.full, .linear)
        if w > 0.001 { img = addPlateDetail(img, p, s: s, dx: OUT_W / 2 - cx, dy: OUT_H / 2 - cy, weight: w) }
    } else if cam.zoom > 1.6 {
        img = img.applyingFilter("CISharpenLuminance", parameters: ["inputSharpness": 0.35, "inputRadius": 1.6])
    }
    let frame = CGRect(x: 0, y: 0, width: OUT_W, height: OUT_H)
    let tilted = abs(cam.tilt) > 0.01 || abs(cam.yaw) > 0.01
    let work = tilted ? frame.insetBy(dx: -320, dy: -320) : frame
    // While tilted, the margin past the screen repeats its edge pixels, so neither the blur nor the turn pulls in black.
    // (The recording's outermost pixels are dark, so the edge that repeats is a few pixels in.)
    img = tilted || cam.blur > 0.3 ? img.cropped(to: img.extent.insetBy(dx: 6, dy: 6)).clampedToExtent().cropped(to: work)
                                   : img.composited(over: background).cropped(to: work)

    // Depth of field: sharp inside a radius around the focus point, blurring outward.
    if cam.blur > 0.3 {
        let fy = OUT_H - cam.fy
        let mask = CIFilter.radialGradient()
        mask.center = CGPoint(x: cam.fx, y: fy); mask.radius0 = Float(cam.focus); mask.radius1 = Float(cam.focus * 2.5 + 60)
        mask.color0 = CIColor(red: 0, green: 0, blue: 0); mask.color1 = CIColor(red: 1, green: 1, blue: 1)
        img = img.clampedToExtent().applyingFilter("CIMaskedVariableBlur", parameters: [
            "inputMask": mask.outputImage!.cropped(to: work), kCIInputRadiusKey: cam.blur]).cropped(to: work)
    }
    if cam.dim > 0.01 {
        let fy = OUT_H - cam.fy
        let v = CIFilter.radialGradient()
        v.center = CGPoint(x: cam.fx, y: fy); v.radius0 = Float(cam.focus * 1.2); v.radius1 = Float(cam.focus * 3.4 + 300)
        v.color0 = CIColor(red: 0, green: 0, blue: 0, alpha: 0); v.color1 = CIColor(red: 0, green: 0, blue: 0, alpha: cam.dim)
        img = v.outputImage!.cropped(to: work).composited(over: img)
    }
    // Tilt: the flat picture turned a few degrees in space, seen with a long lens (only while no screen edge is in frame).
    if tilted {
        let d = 3600.0
        let a = cam.tilt * .pi / 180, b = cam.yaw * .pi / 180
        func p(_ x: Double, _ y: Double) -> CGPoint {
            let x0 = x - OUT_W / 2, y0 = y - OUT_H / 2
            let y1 = y0 * cos(a), z1 = y0 * sin(a)
            let x2 = x0 * cos(b) + z1 * sin(b), z2 = -x0 * sin(b) + z1 * cos(b)
            let k = d / (d + z2)
            return CGPoint(x: OUT_W / 2 + x2 * k, y: OUT_H / 2 + y1 * k)
        }
        img = img.applyingFilter("CIPerspectiveTransform", parameters: [
            "inputTopLeft": CIVector(cgPoint: p(work.minX, work.maxY)), "inputTopRight": CIVector(cgPoint: p(work.maxX, work.maxY)),
            "inputBottomLeft": CIVector(cgPoint: p(work.minX, work.minY)), "inputBottomRight": CIVector(cgPoint: p(work.maxX, work.minY))])
    }
    img = img.composited(over: background).cropped(to: frame)
    return img
}

// MARK: the film

func render(_ film: inout Film, to out: URL, bitrate: Int, scale: Double = 1, from t0: Double = 0, to t1: Double? = nil,
            stills: [Double] = [], stillDir: URL? = nil, master: Bool = false, frameStills: [Int: URL] = [:]) throws {
    try? FileManager.default.removeItem(at: out)
    let W = Int((OUT_W * scale).rounded() / 2) * 2, H = Int((OUT_H * scale).rounded() / 2) * 2
    let writer = try AVAssetWriter(outputURL: out, fileType: master ? .mov : .mp4)
    let color: [String: Any] = [AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_709_2,
                                AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_709_2,
                                AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_709_2]
    // master: ProRes 4444, the lossless-looking file every delivery is encoded from
    let input = AVAssetWriterInput(mediaType: .video, outputSettings: master ? [
        AVVideoCodecKey: AVVideoCodecType.proRes4444, AVVideoWidthKey: W, AVVideoHeightKey: H, AVVideoColorPropertiesKey: color] : [
        AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: W, AVVideoHeightKey: H,
        AVVideoColorPropertiesKey: color,
        AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: bitrate, AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel,
                                          AVVideoExpectedSourceFrameRateKey: 30, AVVideoMaxKeyFrameIntervalKey: 30,
                                          AVVideoAllowFrameReorderingKey: true]])
    input.expectsMediaDataInRealTime = false
    let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: [
        kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA, kCVPixelBufferWidthKey as String: W,
        kCVPixelBufferHeightKey as String: H])
    writer.add(input)
    writer.startWriting(); writer.startSession(atSourceTime: .zero)

    let bg = CIImage(color: film.background).cropped(to: CGRect(x: 0, y: 0, width: OUT_W, height: OUT_H))
    let end = t1 ?? film.duration
    let n = Int(((end - t0) * FPS).rounded())
    var stillsLeft = stills
    for i in 0..<n {
        let t = t0 + Double(i) / FPS
        var pic = bg
        // shots: the later one dissolves in over the earlier during its fadeIn
        let active = film.shots.indices.filter { t >= film.shots[$0].start && t < film.shots[$0].end }
        for (k, idx) in active.enumerated() {
            var img = renderShot(&film.shots[idx], t, background: bg)
            let sh = film.shots[idx]
            if k > 0, sh.fadeIn > 0 {
                let u = clamp01((t - sh.start) / sh.fadeIn)
                let e = Ease.inOut(u)
                let soft = sh.soft * sin(.pi * u)
                if soft > 0.3 {
                    img = img.clampedToExtent().applyingGaussianBlur(sigma: soft).cropped(to: bg.extent)
                    pic = pic.clampedToExtent().applyingGaussianBlur(sigma: soft).cropped(to: bg.extent)
                }
                pic = alpha(img, e).composited(over: pic)
            } else {
                pic = img
            }
        }
        // light sweep across the glass
        for s in film.sweeps where t >= s.t0 && t < s.t0 + s.dur {
            let u = Ease.inOut((t - s.t0) / s.dur)
            let band = sweepBand.transformed(by: CGAffineTransform(scaleX: s.width / 1200, y: 3000 / 64))
            let travel = OUT_W + OUT_H * 0.6 + s.width * 2
            let x = -s.width - OUT_H * 0.3 + travel * u
            let placed = band.transformed(by: CGAffineTransform(translationX: -s.width / 2, y: -1500))
                .transformed(by: CGAffineTransform(rotationAngle: -s.angle * .pi / 180))
                .transformed(by: CGAffineTransform(translationX: x, y: OUT_H / 2))
            pic = alpha(placed, s.alpha * sin(.pi * u)).applyingFilter("CIScreenBlendMode", parameters: [kCIInputBackgroundImageKey: pic]).cropped(to: bg.extent)
        }
        // touch marks: appear, press (1.0 -> 0.88), lift at t; the ring grows to 1.5x and fades over 240 ms
        for touch in film.touches {
            let appear = 0.07, press = 0.12, hold = 0.10, release = 0.24
            let start = touch.t - hold - press - appear
            guard t >= start && t < touch.t + release else { continue }
            let sh = film.shots[touch.shot]
            let (px, py) = project(effectiveCam(sh, t), x: touch.x, y: touch.y)
            let u = t - start
            var discA = 1.0, discS = 1.0, ringA = 1.0, ringS = 1.0
            if u < appear { discA = u / appear; ringA = discA }
            else if u < appear + press { let v = Ease.inOut((u - appear) / press); discS = 1 - 0.12 * v; ringS = discS }
            else if u < appear + press + hold { discS = 0.88; ringS = 0.88 }
            else { let v = clamp01((u - appear - press - hold) / release); discA = 1 - v; discS = 0.88 + 0.12 * v
                   ringA = 1 - v; ringS = 0.88 + 0.62 * Ease.settle(v) }
            func place(_ img: CIImage, _ sc: Double) -> CIImage {
                img.transformed(by: CGAffineTransform(translationX: -80, y: -80)).transformed(by: CGAffineTransform(scaleX: sc, y: sc))
                    .transformed(by: CGAffineTransform(translationX: px, y: OUT_H - py))
            }
            pic = alpha(place(touchDisc, discS), discA).composited(over: pic)
            pic = alpha(place(touchRing, ringS), ringA).composited(over: pic)
        }
        // captions: fade and rise in, fade out
        for c in film.captions where t >= c.t0 && t < c.t1 {
            let img = captionImage(c)
            let inU = ramp(t, c.t0, c.t0 + 0.5, Ease(x1: 0.22, y1: 1, x2: 0.36, y2: 1)), outU = ramp(t, c.t1 - 0.25, c.t1, .inOut)
            let a = clamp01((t - c.t0) / 0.3) * (1 - outU)
            let rise = (1 - inU) * 24
            var placed = img.transformed(by: CGAffineTransform(translationX: 0, y: OUT_H - c.y - img.extent.height + 20 - rise))
            let blur = (1 - inU) * 8
            if blur > 0.3 { placed = placed.applyingGaussianBlur(sigma: blur) }
            pic = alpha(placed, a).composited(over: pic)
        }
        pic = pic.cropped(to: bg.extent)
        if scale != 1 { pic = pic.applyingFilter("CILanczosScaleTransform", parameters: [kCIInputScaleKey: scale, kCIInputAspectRatioKey: 1.0]) }

        while !input.isReadyForMoreMediaData { usleep(2000) }
        var pb: CVPixelBuffer?
        CVPixelBufferPoolCreatePixelBuffer(nil, adaptor.pixelBufferPool!, &pb)
        ciContext.render(pic, to: pb!, bounds: CGRect(x: 0, y: 0, width: W, height: H), colorSpace: sRGB)
        adaptor.append(pb!, withPresentationTime: CMTime(value: CMTimeValue(i), timescale: 30))
        if let url = frameStills[i] {
            try ciContext.writePNGRepresentation(of: pic, to: url, format: .RGBA8, colorSpace: sRGB)
        }
        if let dir = stillDir, let s = stillsLeft.first, t >= s {
            stillsLeft.removeFirst()
            if let cg = ciContext.createCGImage(pic, from: pic.extent) {
                let rep = NSBitmapImageRep(cgImage: cg)
                try rep.representation(using: .png, properties: [:])?.write(to: dir.appendingPathComponent(String(format: "%@-%05.2f.png", film.name, s)))
            }
        }
        if i % 60 == 0 { FileHandle.standardError.write("\(film.name) \(String(format: "%.1f", t)) s\n".data(using: .utf8)!) }
    }
    input.markAsFinished()
    let sem = DispatchSemaphore(value: 0)
    writer.finishWriting { sem.signal() }
    sem.wait()
    if writer.status != .completed { throw writer.error ?? NSError(domain: "render", code: 1) }
}
