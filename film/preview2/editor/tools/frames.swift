// frames <video> <outdir> <maxPixel> <t1> [t2 ...]   (times in seconds from the video's start)
// Also prints the video's duration and size.
import AVFoundation
import AppKit

let args = CommandLine.arguments
let url = URL(fileURLWithPath: args[1])
let outdir = URL(fileURLWithPath: args[2])
let maxPixel = Double(args[3]) ?? 900
let times = args.dropFirst(4).compactMap(Double.init)

let asset = AVURLAsset(url: url)
let sem = DispatchSemaphore(value: 0)
Task {
    let duration = try await asset.load(.duration)
    let track = try await asset.loadTracks(withMediaType: .video).first
    let size = try await track?.load(.naturalSize) ?? .zero
    let fps = try await track?.load(.nominalFrameRate) ?? 0
    print(String(format: "duration %.2f s, size %.0fx%.0f, nominal fps %.1f", duration.seconds, size.width, size.height, fps))
    let gen = AVAssetImageGenerator(asset: asset)
    gen.requestedTimeToleranceBefore = .zero
    gen.requestedTimeToleranceAfter = .zero
    gen.appliesPreferredTrackTransform = true
    gen.maximumSize = CGSize(width: maxPixel, height: maxPixel)
    for t in times {
        do {
            let (image, actual) = try await gen.image(at: CMTime(seconds: t, preferredTimescale: 600))
            let rep = NSBitmapImageRep(cgImage: image)
            let name = String(format: "f-%07.2f.png", t)
            try rep.representation(using: .png, properties: [:])?.write(to: outdir.appendingPathComponent(name))
            print(String(format: "%@ at %.3f", name, actual.seconds))
        } catch {
            print("t=\(t): \(error)")
        }
    }
    sem.signal()
}
sem.wait()
