// check <video> <outdir> [frames to save, comma list | all] : format, timing, frame-to-frame change, saved frames
import AVFoundation
import CoreImage
let a = CommandLine.arguments
let url = URL(fileURLWithPath: a[1]), out = URL(fileURLWithPath: a[2])
try? FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
let save: Set<Int> = a.count > 3 && a[3] != "all" ? Set(a[3].split(separator: ",").compactMap { Int($0) }) : []
let saveAll = a.count > 3 && a[3] == "all"
let asset = AVURLAsset(url: url)
let size = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? Int) ?? 0
print("file \(size) bytes (\(String(format: "%.1f", Double(size) / 1e6)) MB), duration \(asset.duration.seconds) s")
for t in asset.tracks { print("track \(t.mediaType.rawValue) \(t.naturalSize) fps \(t.nominalFrameRate) rate \(String(format: "%.2f", t.estimatedDataRate / 1e6)) Mbps") }
let track = asset.tracks(withMediaType: .video)[0]
let fd = track.formatDescriptions[0] as! CMFormatDescription
let ext = CMFormatDescriptionGetExtensions(fd) as? [String: Any] ?? [:]
print("codec", CMFormatDescriptionGetMediaSubType(fd) == kCMVideoCodecType_H264 ? "h264" : "other",
      "primaries", ext[kCMFormatDescriptionExtension_ColorPrimaries as String] ?? "-",
      "transfer", ext[kCMFormatDescriptionExtension_TransferFunction as String] ?? "-",
      "matrix", ext[kCMFormatDescriptionExtension_YCbCrMatrix as String] ?? "-",
      "fullRange", ext[kCMFormatDescriptionExtension_FullRangeVideo as String] ?? "-")
if let atoms = ext[kCMFormatDescriptionExtension_SampleDescriptionExtensionAtoms as String] as? [String: Any],
   let avcC = atoms["avcC"] as? Data { print("avcC profile_idc \(avcC[1]) level_idc \(avcC[3])") }
let reader = try AVAssetReader(asset: asset)
let o = AVAssetReaderTrackOutput(track: track, outputSettings: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA])
reader.add(o); reader.startReading()
let ctx = CIContext()
var prev: [UInt8]? = nil
var i = 0, lastT = -1.0, badStep = 0
var diffs: [Double] = []
while let sb = o.copyNextSampleBuffer() {
    let t = CMSampleBufferGetPresentationTimeStamp(sb).seconds
    if lastT >= 0, abs(t - lastT - 1.0 / 30) > 0.002 { badStep += 1 }
    lastT = t
    guard let pb = CMSampleBufferGetImageBuffer(sb) else { continue }
    CVPixelBufferLockBaseAddress(pb, .readOnly)
    let w = CVPixelBufferGetWidth(pb), h = CVPixelBufferGetHeight(pb), rb = CVPixelBufferGetBytesPerRow(pb)
    let base = CVPixelBufferGetBaseAddress(pb)!.assumingMemoryBound(to: UInt8.self)
    var small = [UInt8](); small.reserveCapacity((w / 4) * (h / 4) * 3)
    for y in stride(from: 0, to: h, by: 4) { for x in stride(from: 0, to: w, by: 4) { let p = base + y * rb + x * 4; small.append(p[0]); small.append(p[1]); small.append(p[2]) } }
    CVPixelBufferUnlockBaseAddress(pb, .readOnly)
    if let pr = prev { var s = 0; for k in 0..<small.count { s += abs(Int(small[k]) - Int(pr[k])) }; diffs.append(Double(s) / Double(small.count)) } else { diffs.append(0) }
    prev = small
    if saveAll || save.contains(i) {
        let img = CIImage(cvPixelBuffer: pb, options: [.colorSpace: CGColorSpace(name: CGColorSpace.sRGB)!])
        try ctx.writePNGRepresentation(of: img, to: out.appendingPathComponent(String(format: "f%04d.png", i)), format: .RGBA8, colorSpace: CGColorSpace(name: CGColorSpace.sRGB)!)
    }
    i += 1
}
print("frames \(i), uneven steps \(badStep), first pts 0, last pts \(lastT)")
let line = diffs.enumerated().map { String(format: "%d:%.1f", $0.offset, $0.element) }
try line.joined(separator: "\n").write(to: out.appendingPathComponent("diffs.txt"), atomically: true, encoding: .utf8)
let big = diffs.enumerated().filter { $0.element > 3 }.map { String(format: "%d (%.1f)", $0.offset, $0.element) }
print("frame changes > 3:", big.joined(separator: ", "))
