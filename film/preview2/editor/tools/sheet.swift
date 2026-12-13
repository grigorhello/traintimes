// sheet <out.png> <columns> <img1> [img2 ...]: a labelled contact sheet (label = file name), images scaled to 300 px wide.
import AppKit

let args = CommandLine.arguments
let out = URL(fileURLWithPath: args[1])
let cols = Int(args[2]) ?? 5
let files = Array(args.dropFirst(3))
let cellW: CGFloat = 300
var images: [(String, NSImage)] = files.compactMap { f in NSImage(contentsOfFile: f).map { (URL(fileURLWithPath: f).deletingPathExtension().lastPathComponent, $0) } }
guard let first = images.first?.1 else { exit(1) }
let cellH = cellW * first.size.height / first.size.width
let labelH: CGFloat = 28
let rows = (images.count + cols - 1) / cols
let W = Int(CGFloat(cols) * (cellW + 8)), H = Int(CGFloat(rows) * (cellH + labelH + 8))
let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: W, pixelsHigh: H, bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
NSGraphicsContext.saveGraphicsState()
NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
NSColor.darkGray.setFill(); NSRect(x: 0, y: 0, width: W, height: H).fill()
for (i, (name, img)) in images.enumerated() {
    let c = i % cols, r = i / cols
    let x = CGFloat(c) * (cellW + 8) + 4
    let yTop = CGFloat(H) - CGFloat(r) * (cellH + labelH + 8) - 4
    img.draw(in: NSRect(x: x, y: yTop - labelH - cellH, width: cellW, height: cellH))
    (name as NSString).draw(at: NSPoint(x: x + 4, y: yTop - labelH + 4), withAttributes: [.font: NSFont.boldSystemFont(ofSize: 18), .foregroundColor: NSColor.white])
}
NSGraphicsContext.restoreGraphicsState()
try rep.representation(using: .png, properties: [:])!.write(to: out)
print("sheet \(W)x\(H)")
