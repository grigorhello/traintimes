// App Store preview encoder (ffmpeg does not run on this Mac):
//   encode <in> <out.mp4> h264 [Mbps]   re-encodes the picture as H.264 High, Level 4.0, 30 fps, BT.709 (default 11 Mbps)
//   encode <in> <out.mp4> copy          keeps the picture as it is
// Either way the file gets one silent stereo AAC track (48 kHz, 256 kbps constant), as App Store Connect refuses a
// preview with no sound track ("unsupported or corrupted audio"), and the moov atom goes first.
import AVFoundation
import CoreMedia

let args = CommandLine.arguments
let input = URL(fileURLWithPath: args[1]), output = URL(fileURLWithPath: args[2])
let mode = args[3]
let mbps = args.count > 4 ? Double(args[4])! : 11
try? FileManager.default.removeItem(at: output)

let asset = AVURLAsset(url: input)
let sem = DispatchSemaphore(value: 0)
var videoTrack: AVAssetTrack!
var duration = CMTime.zero
Task {
    videoTrack = try! await asset.loadTracks(withMediaType: .video).first!
    duration = try! await asset.load(.duration)
    sem.signal()
}
sem.wait()
let size = videoTrack.naturalSize
let reader = try AVAssetReader(asset: asset)
let readerOut: AVAssetReaderTrackOutput
let writer = try AVAssetWriter(outputURL: output, fileType: .mp4)
writer.shouldOptimizeForNetworkUse = true
let videoIn: AVAssetWriterInput
if mode == "copy" {
    readerOut = AVAssetReaderTrackOutput(track: videoTrack, outputSettings: nil)
    let hint = videoTrack.formatDescriptions.first as! CMFormatDescription
    videoIn = AVAssetWriterInput(mediaType: .video, outputSettings: nil, sourceFormatHint: hint)
} else {
    readerOut = AVAssetReaderTrackOutput(track: videoTrack, outputSettings: [
        kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange])
    videoIn = AVAssetWriterInput(mediaType: .video, outputSettings: [
        AVVideoCodecKey: AVVideoCodecType.h264,
        AVVideoWidthKey: Int(size.width), AVVideoHeightKey: Int(size.height),
        AVVideoColorPropertiesKey: [AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_709_2,
                                    AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_709_2,
                                    AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_709_2],
        AVVideoCompressionPropertiesKey: [
            AVVideoAverageBitRateKey: Int(mbps * 1_000_000),
            AVVideoProfileLevelKey: AVVideoProfileLevelH264High40,
            AVVideoH264EntropyModeKey: AVVideoH264EntropyModeCABAC,
            AVVideoExpectedSourceFrameRateKey: 30,
            AVVideoMaxKeyFrameIntervalKey: 30,
            AVVideoAllowFrameReorderingKey: true]])
}
readerOut.alwaysCopiesSampleData = false
videoIn.expectsMediaDataInRealTime = false
videoIn.transform = videoTrack.preferredTransform
reader.add(readerOut)
writer.add(videoIn)

let rate = 48_000.0
let audioIn = AVAssetWriterInput(mediaType: .audio, outputSettings: [
    AVFormatIDKey: kAudioFormatMPEG4AAC, AVNumberOfChannelsKey: 2, AVSampleRateKey: rate,
    AVEncoderBitRateKey: 256_000, AVEncoderBitRateStrategyKey: AVAudioBitRateStrategy_Constant])
audioIn.expectsMediaDataInRealTime = false
writer.add(audioIn)

reader.startReading()
writer.startWriting()
writer.startSession(atSourceTime: .zero)

var asbd = AudioStreamBasicDescription(mSampleRate: rate, mFormatID: kAudioFormatLinearPCM,
    mFormatFlags: kLinearPCMFormatFlagIsSignedInteger | kLinearPCMFormatFlagIsPacked, mBytesPerPacket: 4,
    mFramesPerPacket: 1, mBytesPerFrame: 4, mChannelsPerFrame: 2, mBitsPerChannel: 16, mReserved: 0)
var pcmFormat: CMAudioFormatDescription?
CMAudioFormatDescriptionCreate(allocator: nil, asbd: &asbd, layoutSize: 0, layout: nil, magicCookieSize: 0,
                               magicCookie: nil, extensions: nil, formatDescriptionOut: &pcmFormat)
let totalFrames = Int((duration.seconds * rate).rounded())
var written = 0
func silence(_ frames: Int, at start: Int) -> CMSampleBuffer {
    var block: CMBlockBuffer?
    CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: frames * 4, blockAllocator: nil,
        customBlockSource: nil, offsetToData: 0, dataLength: frames * 4, flags: kCMBlockBufferAssureMemoryNowFlag,
        blockBufferOut: &block)
    CMBlockBufferFillDataBytes(with: 0, blockBuffer: block!, offsetIntoDestination: 0, dataLength: frames * 4)
    var sample: CMSampleBuffer?
    CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: nil, dataBuffer: block!, formatDescription: pcmFormat!,
        sampleCount: frames, presentationTimeStamp: CMTime(value: CMTimeValue(start), timescale: CMTimeScale(rate)),
        packetDescriptions: nil, sampleBufferOut: &sample)
    return sample!
}

let group = DispatchGroup()
group.enter()
videoIn.requestMediaDataWhenReady(on: DispatchQueue(label: "v")) {
    while videoIn.isReadyForMoreMediaData {
        if let s = readerOut.copyNextSampleBuffer() { videoIn.append(s) } else { videoIn.markAsFinished(); group.leave(); return }
    }
}
group.enter()
audioIn.requestMediaDataWhenReady(on: DispatchQueue(label: "a")) {
    while audioIn.isReadyForMoreMediaData {
        if written >= totalFrames { audioIn.markAsFinished(); group.leave(); return }
        let n = min(4096, totalFrames - written)
        audioIn.append(silence(n, at: written))
        written += n
    }
}
group.wait()
let done = DispatchSemaphore(value: 0)
writer.finishWriting { done.signal() }
done.wait()
if writer.status != .completed { print("FAILED", writer.error as Any); exit(1) }
print("wrote \(output.path)")
