// diff <a.png> <b.png> : rms difference over the whole image, and the box where they differ by more than 24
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
let a = load(CommandLine.arguments[1]), b = load(CommandLine.arguments[2])
precondition(a.w == b.w && a.h == b.h, "sizes differ \(a.w)x\(a.h) vs \(b.w)x\(b.h)")
var e = 0.0, n = 0, x0 = Int.max, y0 = Int.max, x1 = -1, y1 = -1, big = 0
for y in 0..<a.h { for x in 0..<a.w {
    let i = (y * a.w + x) * 4
    var m = 0
    for c in 0..<3 { let d = Int(a.px[i + c]) - Int(b.px[i + c]); e += Double(d * d); m = max(m, abs(d)) }
    n += 3
    if m > 24 { big += 1; x0 = min(x0, x); y0 = min(y0, y); x1 = max(x1, x); y1 = max(y1, y) }
}}
print(String(format: "rms %.2f, %d px differ by >24", sqrt(e / Double(n)), big), big > 0 ? "box \(x0),\(y0)-\(x1),\(y1)" : "")
