// rows <png> <x0> <x1> <y0> <y1> : rows (px) holding bright pixels (lum > 215) between x0 and x1
import Foundation
import CoreGraphics
import ImageIO
let a = CommandLine.arguments
let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: a[1]) as CFURL, nil)!
let img = CGImageSourceCreateImageAtIndex(src, 0, nil)!
let w = img.width, h = img.height
var px = [UInt8](repeating: 0, count: w * h * 4)
let ctx = CGContext(data: &px, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
ctx.draw(img, in: CGRect(x: 0, y: 0, width: w, height: h))
let x0 = Int(a[2])!, x1 = Int(a[3])!, y0 = Int(a[4])!, y1 = Int(a[5])!
var runs: [(Int, Int)] = []
for y in y0..<y1 {
    var n = 0
    for x in x0..<x1 { let i = (y * w + x) * 4; let l = 0.3 * Double(px[i]) + 0.59 * Double(px[i+1]) + 0.11 * Double(px[i+2]); if l > 215 { n += 1 } }
    if n > 2 { if let last = runs.last, last.1 == y - 1 { runs[runs.count - 1].1 = y } else { runs.append((y, y)) } }
}
print(runs.map { "\($0.0)-\($0.1) px (\(String(format: "%.1f", Double($0.0) / 3))-\(String(format: "%.1f", Double($0.1) / 3)) pt)" }.joined(separator: ", "))
