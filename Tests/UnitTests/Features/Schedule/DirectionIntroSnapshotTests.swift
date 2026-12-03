import SnapshotTesting
import SwiftUI
import XCTest
@testable import TrainTimes

/// The first turn's sheet (TT-265, D135; boards 21 to 23 of the Route and stations canvas), 488 pt at the phone's width,
/// light and dark: each step at its last frame (Union picked with "closest", Clarkson 27 km off; the turned route card with
/// the arrow on From; AUTO on the grown switch), Got it and the next train's line.
final class DirectionIntroSnapshotTests: XCTestCase {
    @MainActor func testStep1Light() { snap(step: 0, .light) }
    @MainActor func testStep1Dark() { snap(step: 0, .dark) }
    @MainActor func testStep2Light() { snap(step: 1, .light) }
    @MainActor func testStep2Dark() { snap(step: 1, .dark) }
    @MainActor func testStep3Light() { snap(step: 2, .light) }
    @MainActor func testStep3Dark() { snap(step: 2, .dark) }

    @MainActor
    private func snap(step: Int, _ style: UIUserInterfaceStyle, testName: String = #function, line: UInt = #line) {
        let day = ServiceDay(year: 2026, month: 11, day: 30)
        let look = DirectionLook(
            schedule: FakeRouteTurning(route: DirectionFixtures.route), location: FakeDirectionLocation(),
            stations: DirectionFixtures.stations, store: DirectionStore(defaults: nil),
            clock: FixedClock(now: day.date(hour: 16, minute: 51)), haptics: FakeHaptics(), playsSplash: false
        )
        let intro = DirectionIntro(
            id: 1,
            stations: IntroStations(near: "Union", far: "Clarkson", farKm: 27),
            next: DirectionIntro.NextTrain(station: "Union", departs: day.date(hour: 17, minute: 2)),
            session: FeatureIntroSession(feature: .nearestStation, source: .firstTurn, step: step, loops: false, outcome: .dismissed)
        )
        let sheet = DirectionIntroSheet(look: look, intro: intro, now: day.date(hour: 16, minute: 51))
            .frame(width: Self.size.width, height: Self.size.height)
            .background(TTColor.canvas)
            .environment(\.timeFormatter, TimeFormatter(format: .twelveHour))
            .environment(\.playsFeatureIntros, false)
        assertSnapshot(
            of: sheet,
            as: .image(
                perceptualPrecision: 0.98, layout: .fixed(width: Self.size.width, height: Self.size.height),
                traits: UITraitCollection(userInterfaceStyle: style)
            ),
            testName: testName,
            line: line
        )
    }

    /// The sheet at the iPhone 17 Pro's width.
    @MainActor private static let size = CGSize(width: 402, height: DirectionIntroSheet.height)
}
