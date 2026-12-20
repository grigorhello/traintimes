import SnapshotTesting
import SwiftUI
import XCTest
@testable import TrainTimes

/// The money back reminder (TT-289, D155) against the Live view canvas's boards 63 to 66: the strip under the top of the
/// screen on the canvas ground, and the sheet at the foot of the screen, light and dark; the sheet once more with "Copied".
final class RefundSnapshotTests: XCTestCase {
    @MainActor func testStripLight() { snap(strip, .light) }
    @MainActor func testStripDark() { snap(strip, .dark) }
    @MainActor func testSheetLight() { snap(sheet(), .light) }
    @MainActor func testSheetDark() { snap(sheet(), .dark) }
    @MainActor func testSheetCopiedLight() { snap(sheet(copied: true), .light) }

    private let formatter = TimeFormatter(format: .twelveHour)
    private let day = ServiceDay(year: 2026, month: 12, day: 15)

    /// Tue, Dec 15: the 5:13 PM from Union, due at Clarkson 5:39 PM, there at 5:57 PM.
    private var ride: LateRide {
        LateRide(
            tripId: "T1713", serviceDate: day.dateKey, originId: "UN", originName: "Union Station GO",
            destinationId: "CL", destinationName: "Clarkson GO", lineId: "LW", lineName: "Lakeshore West",
            departs: day.date(hour: 17, minute: 13), due: day.date(hour: 17, minute: 39),
            arrived: day.date(hour: 17, minute: 57), notedAt: day.date(hour: 17, minute: 59), isDemo: false
        )
    }

    @MainActor
    private var strip: some View {
        let next = day.adding(days: 1).date(hour: 8, minute: 0)
        return VStack(spacing: TTSpace.s3) {
            DirectionStripCard.refund(RefundStrip(ride, now: next, formatter: formatter))
            Spacer()
        }
        .padding(.horizontal, TTSpace.s5)
        .padding(.top, 80)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(TTColor.canvas)
    }

    @MainActor
    private func sheet(copied: Bool = false) -> some View {
        VStack(spacing: 0) {
            Spacer(minLength: 0)
            RefundSheetView(sheet: RefundSheet(ride, formatter: formatter), copied: copied)
                .padding(.bottom, 20)
                .background(
                    TTColor.canvas,
                    in: UnevenRoundedRectangle(
                        topLeadingRadius: TTRadius.sheet, topTrailingRadius: TTRadius.sheet, style: .continuous
                    )
                )
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(TTColor.inkTertiary.opacity(0.35))
        .ignoresSafeArea(edges: .bottom)
    }

    @MainActor
    private func snap(_ content: some View, _ style: UIUserInterfaceStyle, testName: String = #function, line: UInt = #line) {
        let view = content
            .environment(\.timeFormatter, formatter)
            // The close button as its solid fallback: dark glass draws differently from one run to the next.
            .environment(\.rendersGlass, false)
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
