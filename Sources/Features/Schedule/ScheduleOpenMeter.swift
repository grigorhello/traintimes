import Foundation
import QuartzCore

/// What the last open of Schedule did (TT-293, D156), for Settings › Testing › Last open and `schedule_hitch`: how many
/// times the timeline moved during the arrival and how many of those glided, whether the route turned, and the longest gap
/// between two frames during the arrival and during the last scroll by hand. One per app, on Schedule's model; the scroll
/// setter reports each move (`scrolled(animated:)`) and the timeline's drag each touch (`riderScrolled()`).
@Observable @MainActor
final class ScheduleOpenMeter {
    struct Record: Equatable {
        var scrolls = 0
        var animated = 0
        var turned = false
        /// The longest gap between two frames from the start of the arrival to its end, in seconds; nil with no frames read.
        var longestGap: TimeInterval?
    }

    /// The last arrival, once it has ended.
    private(set) var last: Record?
    /// The longest gap between two frames during the last scroll by hand, once it has ended.
    private(set) var lastScrollGap: TimeInterval?

    /// A gap this long sends `schedule_hitch`, once per app open.
    static let hitch: TimeInterval = 0.25
    /// A scroll by hand ends this long after its last touch (its coast included).
    static let scrollEnds: Duration = .seconds(1)

    @ObservationIgnored private let frames: (any FrameGapWatching)?
    @ObservationIgnored private var current: Record?
    @ObservationIgnored private var scrollGap: TimeInterval?
    @ObservationIgnored private var scrollTouches = 0
    @ObservationIgnored private var scrollEnd: Task<Void, Never>?
    @ObservationIgnored private var hitchSent = false
    /// How many trains the day shows, kept up to date by Schedule's model.
    @ObservationIgnored var cards = 0

    /// `frames` reads the display's frames; nil (previews, unit tests that do not test it) measures no gaps.
    init(frames: (any FrameGapWatching)? = nil) {
        self.frames = frames
    }

    /// The app is back from the background: a new open, which may send its own hitch.
    func wentToBackground() {
        hitchSent = false
    }

    /// An arrival starts: the moves are counted from here (also the launch's jump under the splash).
    func beginArrival() {
        current = Record()
    }

    /// The arrival's motion shows (the splash has lifted, or nothing covers it): its frames are read from here, so the
    /// launch's own first frames under the splash never count.
    func arrivalPlays() {
        guard current != nil else { return }
        watchFrames()
    }

    /// The route turned in this arrival.
    func turned() {
        current?.turned = true
    }

    /// The arrival has played.
    func endArrival() {
        guard let record = current else { return }
        current = nil
        last = record
        stopFramesIfIdle()
    }

    /// The scroll setter moved the timeline.
    func scrolled(animated: Bool) {
        guard current != nil else { return }
        current?.scrolls += 1
        if animated { current?.animated += 1 }
    }

    /// A drag on the timeline moved: the scroll by hand runs until `scrollEnds` after the last one. Cheap, and observed by
    /// nothing, so a drag never redraws Schedule.
    func riderScrolled() {
        scrollTouches += 1
        guard scrollEnd == nil else { return }
        if scrollGap == nil { scrollGap = 0 }
        watchFrames()
        scrollEnd = Task { [weak self] in
            var seen = -1
            while let self, !Task.isCancelled, seen != self.scrollTouches {
                seen = self.scrollTouches
                try? await Task.sleep(for: Self.scrollEnds)
            }
            self?.endScroll()
        }
    }

    private func endScroll() {
        scrollEnd = nil
        lastScrollGap = scrollGap
        scrollGap = nil
        stopFramesIfIdle()
    }

    private func watchFrames() {
        frames?.start { [weak self] gap in self?.frame(gap) }
    }

    private func stopFramesIfIdle() {
        guard current == nil, scrollEnd == nil else { return }
        frames?.stop()
    }

    private func frame(_ gap: TimeInterval) {
        if var record = current {
            record.longestGap = max(record.longestGap ?? 0, gap)
            current = record
            if gap >= Self.hitch { sendHitch(.arrival, gap: gap, turned: record.turned) }
        }
        if let scrollGap {
            self.scrollGap = max(scrollGap, gap)
            if gap >= Self.hitch, current == nil { sendHitch(.scroll, gap: gap, turned: false) }
        }
    }

    private func sendHitch(_ phase: ScheduleHitchPhase, gap: TimeInterval, turned: Bool) {
        guard !hitchSent else { return }
        hitchSent = true
        let ms = Int((gap * 1000 / 50).rounded()) * 50
        Analytics.track(.scheduleHitch(phase: phase, ms: ms, turned: turned, cards: cards))
    }
}

/// Reads the gaps between the display's frames while started: a frame drawn late (the main thread busy) is a long gap.
@MainActor
protocol FrameGapWatching: AnyObject {
    /// Calls `onGap` with each gap between two frames, in seconds, until `stop()`. A second start keeps one watch.
    func start(_ onGap: @escaping @MainActor (TimeInterval) -> Void)
    func stop()
}

/// The display's frames, through a `CADisplayLink` on the main run loop, only while a watch runs.
@MainActor
final class DisplayLinkFrames: FrameGapWatching {
    private var link: CADisplayLink?
    private var previous: CFTimeInterval?
    private var onGap: (@MainActor (TimeInterval) -> Void)?

    init() {}

    func start(_ onGap: @escaping @MainActor (TimeInterval) -> Void) {
        self.onGap = onGap
        guard link == nil else { return }
        previous = nil
        let link = CADisplayLink(target: FrameTarget(owner: self), selector: #selector(FrameTarget.frame(_:)))
        link.add(to: .main, forMode: .common)
        self.link = link
    }

    func stop() {
        link?.invalidate()
        link = nil
        previous = nil
        onGap = nil
    }

    fileprivate func frame(at timestamp: CFTimeInterval) {
        if let previous { onGap?(timestamp - previous) }
        previous = timestamp
    }
}

/// The display link holds its target strongly: this small one, so the frames object is never kept alive by the link.
@MainActor
private final class FrameTarget: NSObject {
    weak var owner: DisplayLinkFrames?

    init(owner: DisplayLinkFrames) {
        self.owner = owner
    }

    @objc func frame(_ link: CADisplayLink) {
        owner?.frame(at: link.timestamp)
    }
}
