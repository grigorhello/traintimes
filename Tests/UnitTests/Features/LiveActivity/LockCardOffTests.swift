import XCTest
@testable import TrainTimes

/// The Live Activity with Settings › Lock Screen card off (TT-264, D136): every card ends, and turning it on again brings
/// back none of the cards the switch ended, while a train or ride that had no card gets one as usual.
@MainActor
final class LockCardOffTests: XCTestCase {
    private let day = ServiceDay(year: 2026, month: 11, day: 30)
    private func ride(_ tripId: String) -> Ride { Ride(trip: TripKey(serviceDay: day, tripId: tripId), from: "UN", to: "CL") }

    func testEveryCardEndsAndTheOnesItEndedCountAsStarted() {
        let riding = ride("LW-1713")
        let departure = ride("LW-1743")
        let pass = RideLiveActivity.offPass(cards: [(riding, false), (departure, true)], riding: riding)
        XCTAssertEqual(pass.ends, [riding, departure])
        XCTAssertEqual(pass.startedRide, riding, "the ride's card does not come back")
        XCTAssertEqual(pass.departures, [departure], "nor the departure card it ended")
    }

    /// A ride that started while the switch was off had no card: it is not marked, so on again its card starts.
    func testARideWithNoCardIsNotMarked() {
        let pass = RideLiveActivity.offPass(cards: [], riding: ride("LW-1713"))
        XCTAssertEqual(pass, RideLiveActivity.OffPass(ends: [], startedRide: nil, departures: []))
    }

    /// A ride that became the departure card's ride (the hand-off) keeps the mark from that card.
    func testTheHandedOffCardMarksItsRide() {
        let riding = ride("LW-1713")
        let pass = RideLiveActivity.offPass(cards: [(riding, true)], riding: riding)
        XCTAssertEqual(pass.startedRide, riding)
        XCTAssertEqual(pass.departures, [riding])
    }
}
