import SnapshotTesting
import SwiftUI
import XCTest
@testable import TrainTimes

/// The first train strip (TT-288, D159) against the Schedule canvas's boards 29 to 36: the strip on the canvas ground, and
/// the sheet, 488 pt at the phone's width, on its first and last steps, light and dark.
final class FirstTrainSnapshotTests: XCTestCase {
    @MainActor func testStripLight() { snapStrip(.light) }
    @MainActor func testStripDark() { snapStrip(.dark) }
    @MainActor func testSheetStep1Light() { snapSheet(step: 0, .light) }
    @MainActor func testSheetStep1Dark() { snapSheet(step: 0, .dark) }
    @MainActor func testSheetStep3Light() { snapSheet(step: 2, .light) }
    @MainActor func testSheetStep3Dark() { snapSheet(step: 2, .dark) }

    @MainActor
    private func snapStrip(_ style: UIUserInterfaceStyle, testName: String = #function, line: UInt = #line) {
        let view = VStack(spacing: TTSpace.s3) {
            DirectionStripCard.firstTrain(onShowMe: {}, onNotNow: {})
            Spacer()
        }
        .padding(.horizontal, TTSpace.s5)
        .padding(.top, 80)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(TTColor.canvas)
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

    @MainActor
    private func snapSheet(step: Int, _ style: UIUserInterfaceStyle, testName: String = #function, line: UInt = #line) {
        let strip = FirstTrainStrip(shows: false, defaults: nil, hasTrain: { false }, haptics: FakeHaptics())
        let intro = FirstTrainIntro(
            id: 1,
            session: FeatureIntroSession(feature: .lockCard, source: .firstTrain, step: step, loops: false, outcome: .dismissed)
        )
        let sheet = FirstTrainSheet(strip: strip, intro: intro)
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
    @MainActor private static let size = CGSize(width: 402, height: FirstTrainSheet.height)
}
