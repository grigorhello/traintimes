import UIKit
import XCTest
@testable import TrainTimes

/// One glide per scroll request (TT-293, D156): the corrections after a request never glide and never start its glide
/// again; a correction within a point of the place moves nothing.
@MainActor
final class ScrollOffsetSetterTests: XCTestCase {
    private struct Rig {
        let window: UIWindow
        let scrollView: UIScrollView
        let marker: UIView
        let coordinator: ScrollOffsetSetter.Coordinator
        let meter: ScheduleOpenMeter
    }

    /// A day's timeline, 5000 pt tall, in a window, with the setter's view in its content and an arrival being measured.
    private func rig(offset: CGFloat) -> Rig {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        let window = scene.map { UIWindow(windowScene: $0) } ?? UIWindow()
        window.frame = CGRect(x: 0, y: 0, width: 402, height: 874)
        let scrollView = UIScrollView(frame: CGRect(x: 0, y: 0, width: 402, height: 700))
        scrollView.contentInsetAdjustmentBehavior = .never
        scrollView.contentSize = CGSize(width: 402, height: 5000)
        let marker = UIView()
        scrollView.addSubview(marker)
        window.addSubview(scrollView)
        window.isHidden = false
        let meter = ScheduleOpenMeter()
        meter.beginArrival()
        let coordinator = ScrollOffsetSetter.Coordinator()
        coordinator.offset = offset
        coordinator.meter = meter
        return Rig(window: window, scrollView: scrollView, marker: marker, coordinator: coordinator, meter: meter)
    }

    /// The request glides; its 150 ms, 600 ms and settle corrections wait for the glide and add no second glide.
    func testCorrectionsNeverGlideAgain() async throws {
        let rig = rig(offset: 1200)
        rig.coordinator.carryOut(ScrollOrder(token: 1, animated: true), from: rig.marker)
        // The cards were measured meanwhile: Now's place moved 40 pt.
        rig.coordinator.offset = 1240
        rig.coordinator.carryOut(ScrollOrder(token: 2, corrects: true), from: rig.marker)
        try await Task.sleep(for: .milliseconds(150))
        rig.coordinator.carryOut(ScrollOrder(token: 3, corrects: true), from: rig.marker)
        try await Task.sleep(for: .seconds(ScrollOffsetSetter.Coordinator.glideLimit + 0.3))
        rig.coordinator.carryOut(ScrollOrder(token: 4, corrects: true), from: rig.marker)

        rig.meter.endArrival()
        let record = try XCTUnwrap(rig.meter.last)
        XCTAssertEqual(record.animated, 1, "One glide")
        XCTAssertLessThanOrEqual(record.scrolls, 2, "The glide, then at most one move without animation")
        XCTAssertEqual(rig.scrollView.contentOffset.y, 1240, accuracy: 0.5)
        rig.window.isHidden = true
    }

    /// A correction to where the timeline already stands moves nothing.
    func testACorrectionWithinAPointMovesNothing() {
        let rig = rig(offset: 800)
        rig.scrollView.contentOffset = CGPoint(x: 0, y: 799.6)
        // UIKit puts the offset on the screen's pixel grid (799.67 at 3×), still within a point of the place.
        let standing = rig.scrollView.contentOffset.y
        XCTAssertEqual(standing, 800, accuracy: 0.99)
        rig.coordinator.carryOut(ScrollOrder(token: 1, corrects: true), from: rig.marker)
        rig.meter.endArrival()
        XCTAssertEqual(rig.meter.last?.scrolls, 0)
        XCTAssertEqual(rig.scrollView.contentOffset.y, standing)
        rig.window.isHidden = true
    }
}
