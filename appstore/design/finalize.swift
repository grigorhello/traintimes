// finalize <in.png> <out-1320.png> <out-1206.png>: the rendered page as an opaque sRGB PNG (no alpha, as App Store
// Connect asks) at 1320 x 2868, and the same picture at 1206 x 2622 (Lanczos) for the medium-display slot.
import CoreImage
import ImageIO
import UniformTypeIdentifiers
let a = CommandLine.arguments
let ctx = CIContext(options: [.workingColorSpace: CGColorSpace(name: CGColorSpace.sRGB)!])
let srgb = CGColorSpace(name: CGColorSpace.sRGB)!
guard let src = CIImage(contentsOf: URL(fileURLWithPath: a[1]), options: [.colorSpace: srgb]) else { fatalError("read") }
func write(_ img: CIImage, _ w: Int, _ h: Int, _ path: String) {
    var im = img
    if Int(img.extent.width) != w || Int(img.extent.height) != h {
        let f = CIFilter(name: "CILanczosScaleTransform")!
        f.setValue(img, forKey: kCIInputImageKey)
        f.setValue(Double(h) / img.extent.height, forKey: kCIInputScaleKey)
        f.setValue((Double(w) / img.extent.width) / (Double(h) / img.extent.height), forKey: kCIInputAspectRatioKey)
        im = f.outputImage!.cropped(to: CGRect(x: 0, y: 0, width: w, height: h))
    }
    let cg = ctx.createCGImage(im, from: CGRect(x: 0, y: 0, width: w, height: h), format: .RGBA8, colorSpace: srgb)!
    let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: srgb,
                      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    c.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1)); c.fill(CGRect(x: 0, y: 0, width: w, height: h))
    c.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
    let out = c.makeImage()!
    let d = CGImageDestinationCreateWithURL(URL(fileURLWithPath: path) as CFURL, UTType.png.identifier as CFString, 1, nil)!
    CGImageDestinationAddImage(d, out, nil)
    CGImageDestinationFinalize(d)
}
write(src, 1320, 2868, a[2])
write(src, 1206, 2622, a[3])
