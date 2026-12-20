import SnapshotTesting
import SwiftUI
import XCTest
@testable import TrainTimes

/// Share my train (TT-291, D160) against the Share my train canvas's boards 1 to 4, light and dark: the share button 8 pt
/// before the close button, the same 44 pt glass circle, on the ride screen and on Trip details. The other Trip details and
/// ride snapshots leave the button out (`\.showsShareButton` is off in the unit test host).
final class ShareSnapshotTests: XCTestCase {
    /// Boards 1 and 3: the demo ride at 5:32 PM.
    @MainActor func testRideLight() async { snap(await ride(), .light) }
    @MainActor func testRideDark() async { snap(await ride(), .dark) }
    /// Boards 2 and 4: the 7:32 AM train at 7:21 AM, "I’m on board" with the empty bell.
    @MainActor func testTripLight() async throws { snap(try await trip(), .light) }
    @MainActor func testTripDark() async throws { snap(try await trip(), .dark) }

    @MainActor
    private func ride() async -> TripDetailsViewModel {
        await DemoRideRig.started(at: DemoRideRig.time(17, 32)).tripDetails()
    }

    @MainActor
    private func trip() async throws -> TripDetailsViewModel {
        try await TripDetailsViewModel.onBoardFixture(alerts: AlertFixtures.rules(FakeAlertServer()))
    }

    @MainActor
    private func snap(
        _ model: TripDetailsViewModel, _ style: UIUserInterfaceStyle, testName: String = #function, line: UInt = #line
    ) {
        let view = TripDetailsView(viewModel: model)
            .environment(\.showsShareButton, true)
            .environment(\.timeFormatter, TimeFormatter(format: .twelveHour))
            // Dark glass is drawn differently from one run to the next (TT-163): the solid fallback here, the glass on the
            // simulator.
            .environment(\.rendersGlass, false)
            .environment(\.playsRideMotion, false)
        layOutOnce(view)
        // The whole failure message on one line, so the CI log shows how far the image is from the reference.
        let failure = verifySnapshot(
            of: view,
            as: .image(
                drawHierarchyInKeyWindow: true,
                precision: glassSnapshotPrecision,
                perceptualPrecision: 0.98,
                layout: .device(config: .iPhone17Pro),
                traits: UITraitCollection(userInterfaceStyle: style)
            ).comparedAsRecorded,
            file: #filePath,
            testName: testName,
            line: line
        )
        if let failure {
            XCTFail(failure.replacingOccurrences(of: "\n", with: " | "), line: line)
        }
    }
}
