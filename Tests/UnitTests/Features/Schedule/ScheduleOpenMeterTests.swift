import XCTest
@testable import TrainTimes

/// What the last open of Schedule did (TT-293, D156): its moves, whether the route turned, its longest frame gap, the
/// longest during a scroll by hand, and `schedule_hitch` once per open.
@MainActor
final class ScheduleOpenMeterTests: XCTestCase {
    private var recorder: RecordingAnalytics!

    override func setUp() async throws {
        try await super.setUp()
        recorder = RecordingAnalytics.install()
    }

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    /// Frames a test sends by hand.
    @MainActor
    private final class FakeFrames: FrameGapWatching {
        private var onGap: (@MainActor (TimeInterval) -> Void)?
        private(set) var stops = 0
        var isRunning: Bool { onGap != nil }

        func start(_ onGap: @escaping @MainActor (TimeInterval) -> Void) { self.onGap = onGap }

        func stop() {
            onGap = nil
            stops += 1
        }

        func gap(_ seconds: TimeInterval) { onGap?(seconds) }
    }

    func testAnArrivalCountsItsMovesAndItsLongestGap() {
        let frames = FakeFrames()
        let meter = ScheduleOpenMeter(frames: frames)
        meter.scrolled(animated: true)
        XCTAssertNil(meter.last, "A move outside an arrival is not counted")

        meter.beginArrival()
        meter.scrolled(animated: false)
        XCTAssertFalse(frames.isRunning, "Under the splash no frame counts")
        meter.arrivalPlays()
        meter.turned()
        meter.scrolled(animated: true)
        frames.gap(0.016)
        frames.gap(0.08)
        meter.endArrival()

        XCTAssertEqual(meter.last, .init(scrolls: 2, animated: 1, turned: true, longestGap: 0.08))
        XCTAssertFalse(frames.isRunning)
        XCTAssertEqual(recorder.events, [], "No gap of 250 ms")
    }

    /// A gap of 250 ms or more during the arrival sends one event for the open, its length rounded to 50 ms.
    func testAHitchDuringTheArrivalSendsOneEvent() {
        let frames = FakeFrames()
        let meter = ScheduleOpenMeter(frames: frames)
        meter.cards = 42
        meter.beginArrival()
        meter.turned()
        meter.arrivalPlays()
        frames.gap(0.31)
        frames.gap(0.5)
        meter.endArrival()

        XCTAssertEqual(recorder.events, [
            AnalyticsEvent("schedule_hitch", [
                "phase": .string("arrival"), "ms": .int(300), "turned": .bool(true), "cards": .int(42),
            ])
        ])

        // The same open scrolled by hand: nothing more.
        meter.riderScrolled()
        frames.gap(0.4)
        XCTAssertEqual(recorder.events.count, 1)

        // A new open may send its own.
        meter.wentToBackground()
        meter.beginArrival()
        meter.arrivalPlays()
        frames.gap(0.26)
        XCTAssertEqual(recorder.names, ["schedule_hitch", "schedule_hitch"])
    }

    /// A scroll by hand ends a second after its last touch, with its longest gap kept for Last open.
    func testAScrollByHandKeepsItsLongestGap() async throws {
        let frames = FakeFrames()
        let meter = ScheduleOpenMeter(frames: frames)
        meter.riderScrolled()
        XCTAssertTrue(frames.isRunning)
        frames.gap(0.016)
        meter.riderScrolled()
        frames.gap(0.27)
        XCTAssertNil(meter.lastScrollGap, "Still scrolling")
        XCTAssertEqual(recorder.events, [
            AnalyticsEvent("schedule_hitch", [
                "phase": .string("scroll"), "ms": .int(250), "turned": .bool(false), "cards": .int(0),
            ])
        ])

        for _ in 0..<300 where meter.lastScrollGap == nil {
            try await Task.sleep(for: .milliseconds(10))
        }
        XCTAssertEqual(meter.lastScrollGap, 0.27)
        XCTAssertFalse(frames.isRunning)
    }
}
