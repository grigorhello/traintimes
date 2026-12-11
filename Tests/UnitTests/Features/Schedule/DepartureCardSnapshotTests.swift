import SnapshotTesting
import SwiftUI
import XCTest
@testable import TrainTimes

/// TT-157: every card state on the Card states canvas, light and dark, at the timeline's card width (82 pt in from the
/// left, 20 pt from the right). Page A: next on time, platform not published, departing, later on time, delayed with the
/// alert on, later delayed. Page B: cancelled, stop skipped, no live data, stale (Scheduled), 24-hour, the widest case.
final class DepartureCardSnapshotTests: XCTestCase {
    @MainActor func testCardStatesALight() { snap(Self.pageA, .light) }
    @MainActor func testCardStatesADark() { snap(Self.pageA, .dark) }
    @MainActor func testCardStatesBLight() { snap(Self.pageB, .light) }
    @MainActor func testCardStatesBDark() { snap(Self.pageB, .dark) }
    /// TT-162: the next train waits for its platform (the pill, static), alone and with two later dash cards.
    @MainActor func testPlatformPillCardLight() { snap([Self.waiting], .light) }
    @MainActor func testPlatformPillCardDark() { snap([Self.waiting], .dark) }
    @MainActor func testPlatformPillListLight() { snap(Self.pillList, .light) }
    @MainActor func testPlatformPillListDark() { snap(Self.pillList, .dark) }
    /// TT-190: the bell's four faces on the spec board, top to bottom: outline, waiting (half strength while the alert is
    /// saved), filled, crossed (notifications off).
    @MainActor func testBellFacesLight() { snap(Self.bellFaces, .light) }
    @MainActor func testBellFacesDark() { snap(Self.bellFaces, .dark) }
    /// TT-233 (D114), board 1: on its way in, Boarding, Boarding past its time ("Departing"), Departed, Boarding and late
    /// with the alert on, and the clock's last minute with no train position.
    @MainActor func testBoardingLight() { snap(Self.boarding, .light) }
    @MainActor func testBoardingDark() { snap(Self.boarding, .dark) }
    /// TT-245 (D122): Union's paired platforms in the pill: next on time, boarding (the filled pill), late with the alert
    /// on and a long ride (the widest row), and 24-hour.
    @MainActor func testUnionPairsLight() { snap(Self.unionPairs, .light) }
    @MainActor func testUnionPairsDark() { snap(Self.unionPairs, .dark) }
    /// TT-256 (D130), Card states board 9, option A: the train you ride, "You’re on board", in its ordinary colours with the
    /// ride's arrival: left and late (the board's 4:29 PM, alert on), left on time, the widest row ("Arrival 12:58 PM"),
    /// 24-hour, and boarding before it leaves (the filled pill stays).
    @MainActor func testOnBoardLight() { snap(Self.onBoard, .light) }
    @MainActor func testOnBoardDark() { snap(Self.onBoard, .dark) }
    /// TT-273 (D141), Trip details canvas board 13: a late train names its scheduled time, struck, after the expected one.
    /// The widest row first ("12:41 PM" over "12:32 PM" on the next train with the bolt and the bell on), a later train 15
    /// min late, 2 min late (On time, D12, the time in ink), late and departed, and 24-hour.
    @MainActor func testLateLight() { snap(Self.late, .light) }
    @MainActor func testLateDark() { snap(Self.late, .dark) }

    private struct Sample {
        let card: DepartureCard
        var bell: AlertBellModel.Bell = .off
    }

    private static let day = ServiceDay(year: 2026, month: 11, day: 5)
    private static let twelve = TimeFormatter(format: .twelveHour)

    private static func sample(
        _ hour: Int, _ minute: Int, minutes: Int = 40, platform: Platform = .pending, express: Bool = false,
        status: TrainStatus = .onTime, delay: Int = 0, isNext: Bool = false, nowBefore: TimeInterval = 11 * 60,
        nextUsableBelow: Bool = true, awaitsPlatform: Bool = false, isDeparted: Bool = false, isBoarding: Bool = false,
        formatter: TimeFormatter = twelve, bell: AlertBellModel.Bell = .off, ride: (minutes: Int, isLate: Bool)? = nil
    ) -> Sample {
        let departure = day.date(hour: hour, minute: minute)
        let trip = Trip(
            key: TripKey(serviceDay: day, tripId: "T\(hour)\(minute)\(minutes)\(delay)"),
            scheduledDeparture: departure,
            scheduledArrival: departure.addingTimeInterval(TimeInterval(minutes * 60)),
            platform: platform,
            tags: express ? [.express] : []
        )
        let shift = TimeInterval(delay * 60)
        let resolved = Departure(
            trip: trip,
            status: status,
            expectedDeparture: delay > 0 ? departure.addingTimeInterval(shift) : nil,
            expectedArrival: delay > 0 ? trip.scheduledArrival.addingTimeInterval(shift) : nil
        )
        let now = resolved.departureTime.addingTimeInterval(-nowBefore)
        let riding = ride.map {
            RiddenTrain(
                key: trip.key, originId: "UN", destinationId: "CL",
                arrival: resolved.departureTime.addingTimeInterval(TimeInterval($0.minutes * 60)), isLate: $0.isLate
            )
        }
        let card = DepartureCard(
            resolved, isNext: isNext, nextUsableBelow: nextUsableBelow, awaitsPlatform: awaitsPlatform, isDeparted: isDeparted,
            isBoarding: isBoarding, riding: riding, now: now, formatter: formatter
        )
        return Sample(card: card, bell: bell)
    }

    private static var boarding: [Sample] {
        [
            sample(17, 58, platform: .published("7"), express: true, isNext: true, nowBefore: 14 * 60),
            sample(17, 58, platform: .published("7"), express: true, isNext: true, nowBefore: 8 * 60, isBoarding: true),
            sample(17, 58, platform: .published("7"), express: true, isNext: true, nowBefore: -60, isBoarding: true),
            sample(17, 58, platform: .published("7"), express: true, nowBefore: -90, isDeparted: true),
            sample(17, 58, platform: .published("7"), express: true, status: .delayed(minutes: 6, reportedAt: reported),
                   delay: 6, isNext: true, nowBefore: 9 * 60, isBoarding: true, bell: .on),
            sample(17, 58, platform: .published("7"), express: true, isNext: true, nowBefore: 30),
        ]
    }

    private static var unionPairs: [Sample] {
        [
            sample(8, 47, minutes: 36, platform: .published("5/6"), isNext: true),
            sample(8, 47, minutes: 36, platform: .published("12/13"), express: true, isNext: true, nowBefore: 8 * 60, isBoarding: true),
            sample(12, 32, minutes: 72, platform: .published("12/13"), express: true,
                   status: .delayed(minutes: 15, reportedAt: reported), delay: 15, isNext: true, nowBefore: 14 * 60, bell: .on),
            sample(17, 10, platform: .published("26/27"), express: true, isNext: true, formatter: TimeFormatter(format: .twentyFourHour)),
        ]
    }

    private static var onBoard: [Sample] {
        [
            sample(16, 29, minutes: 25, express: true, nowBefore: -5 * 60, isDeparted: true, bell: .on, ride: (29, true)),
            sample(16, 29, minutes: 25, express: true, nowBefore: -5 * 60, isDeparted: true, ride: (25, false)),
            sample(12, 29, minutes: 25, express: true, nowBefore: -5 * 60, isDeparted: true, bell: .on, ride: (29, true)),
            sample(16, 29, minutes: 25, express: true, nowBefore: -5 * 60, isDeparted: true,
                   formatter: TimeFormatter(format: .twentyFourHour), ride: (29, true)),
            sample(16, 29, minutes: 25, platform: .published("7"), express: true, isNext: true, nowBefore: 3 * 60,
                   isBoarding: true, ride: (25, false)),
        ]
    }

    private static var late: [Sample] {
        [
            sample(12, 32, minutes: 72, platform: .published("26"), express: true,
                   status: .delayed(minutes: 9, reportedAt: reported), delay: 9, isNext: true, nowBefore: 14 * 60, bell: .on),
            sample(12, 32, minutes: 72, express: true, status: .delayed(minutes: 15, reportedAt: reported), delay: 15, bell: .on),
            sample(7, 32, platform: .published("2"), delay: 2, isNext: true, nowBefore: 20 * 60),
            sample(7, 32, platform: .published("2"), status: .delayed(minutes: 9, reportedAt: reported), delay: 9,
                   nowBefore: -5 * 60, isDeparted: true, bell: .on),
            sample(17, 10, platform: .published("4"), express: true, status: .delayed(minutes: 6, reportedAt: reported), delay: 6,
                   isNext: true, formatter: TimeFormatter(format: .twentyFourHour)),
        ]
    }

    private static var waiting: Sample { sample(7, 58, express: true, isNext: true, awaitsPlatform: true) }

    /// The board's list: only the next train carries the pill; later trains keep the dash.
    private static var pillList: [Sample] {
        [waiting, sample(8, 21, minutes: 35, express: true), sample(8, 47, minutes: 44)]
    }

    private static var reported: Date { day.date(hour: 7, minute: 20) }

    private static var bellFaces: [Sample] {
        [
            sample(7, 32, platform: .published("2"), isNext: true),
            sample(7, 58, express: true, bell: .waiting),
            sample(8, 21, minutes: 35, express: true, bell: .on),
            sample(8, 47, minutes: 44, bell: .crossed),
        ]
    }

    private static var pageA: [Sample] {
        [
            sample(7, 58, platform: .published("2"), express: true, isNext: true),
            sample(7, 58, isNext: true),
            sample(7, 58, platform: .published("2"), express: true, isNext: true, nowBefore: 30),
            sample(8, 21, minutes: 35, express: true),
            sample(7, 32, platform: .published("2"), status: .delayed(minutes: 9, reportedAt: reported), delay: 9,
                   isNext: true, nowBefore: 20 * 60, bell: .on),
            sample(8, 28, express: true, status: .delayed(minutes: 5, reportedAt: reported), delay: 5),
        ]
    }

    private static var pageB: [Sample] {
        [
            sample(17, 28, status: .cancelled(reportedAt: reported)),
            sample(7, 32, status: .stopSkipped),
            sample(9, 47, minutes: 46, status: .scheduled),
            sample(7, 58, express: true, status: .stale(lastReported: reported)),
            sample(17, 10, platform: .published("4"), express: true, isNext: true, formatter: TimeFormatter(format: .twentyFourHour)),
            sample(12, 32, minutes: 72, platform: .published("26"), express: true,
                   status: .delayed(minutes: 15, reportedAt: reported), delay: 15, bell: .on),
        ]
    }

    @MainActor
    private func snap(_ samples: [Sample], _ style: UIUserInterfaceStyle, testName: String = #function, line: UInt = #line) {
        let view = VStack(spacing: TTSpace.s3) {
            ForEach(Array(samples.enumerated()), id: \.offset) { item in
                DepartureCardView(card: item.element.card, bell: item.element.bell, onOpen: {}, onSize: { _ in })
            }
            Spacer(minLength: 0)
        }
        .padding(.leading, 82)
        .padding(.trailing, TTSpace.s5)
        .padding(.top, 60)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(TTColor.canvas)
        .environment(\.skeletonPulses, false)
        assertSnapshot(
            of: view,
            as: .image(perceptualPrecision: 0.98, layout: .device(config: .iPhone17Pro), traits: UITraitCollection(userInterfaceStyle: style)),
            testName: testName,
            line: line
        )
    }
}
