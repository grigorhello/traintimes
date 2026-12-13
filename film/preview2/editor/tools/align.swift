// align <recording.png> <plate@3x.png> <x0> <y0> <range px> : finds the pixel offset of the plate in the recording
import Foundation
import CoreGraphics
import ImageIO

func load(_ path: String) -> (w: Int, h: Int, px: [UInt8]) {
    let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil)!
    let img = CGImageSourceCreateImageAtIndex(src, 0, nil)!
    let w = img.width, h = img.height
    var px = [UInt8](repeating: 0, count: w * h * 4)
    let ctx = CGContext(data: &px, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                        space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    ctx.draw(img, in: CGRect(x: 0, y: 0, width: w, height: h))
    return (w, h, px)
}
let a = CommandLine.arguments
let rec = load(a[1]), plate = load(a[2])
let x0 = Int(a[3])!, y0 = Int(a[4])!, r = Int(a[5])!
var best = (Double.infinity, 0, 0)
var pts: [(Int, Int, Double)] = []
for py in 0..<plate.h { for px in 0..<plate.w {
    let i = (py * plate.w + px) * 4
    if plate.px[i + 3] > 242 { pts.append((px, py, 0)) }
}}
for dy in -r...r { for dx in -r...r {
    var e = 0.0
    for (px, py, _) in pts {
        let x = x0 + dx + px, y = y0 + dy + py
        if x < 0 || y < 0 || x >= rec.w || y >= rec.h { e += 3 * 65025; continue }
        let i = (py * plate.w + px) * 4, j = (y * rec.w + x) * 4
        for c in 0..<3 { let d = Double(plate.px[i + c]) - Double(rec.px[j + c]); e += d * d }
    }
    if e < best.0 { best = (e, dx, dy) }
}}
print("points \(pts.count) best dx \(best.1) dy \(best.2) -> origin px \(x0 + best.1), \(y0 + best.2) rms \(sqrt(best.0 / Double(pts.count * 3)))")
