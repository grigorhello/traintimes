import XCTest
@testable import TrainTimes

/// Share my train (TT-291, D160): the two texts with the one time formatter, the expected time when late, and the link's
/// four values, which a friend's app reads back as that train.
final class SharedTrainTests: XCTestCase {
    private let day = ServiceDay(year: 2026, month: 12, day: 20)
    private let clarkson = Station(id: "CL", name: "Clarkson GO")
    private let union = Station(id: "UN", name: "Union Station GO")
    private let twelve = TimeFormatter(format: .twelveHour)
    private let twentyFour = TimeFormatter(format: .twentyFourHour)

    private func train(arrival minute: Int = 39, riding: Bool = false) -> SharedTrain {
        SharedTrain(
            key: TripKey(serviceDay: day, tripId: "20261220-LW-1609"), from: clarkson, to: union,
            departure: day.date(hour: 17, minute: 13), arrival: day.date(hour: 17, minute: minute), isRiding: riding
        )
    }

    func testBeforeTheRide() {
        XCTAssertEqual(train().text(twelve), "I’m taking the 5:13 PM from Clarkson. Arriving at Union at 5:39 PM.")
        XCTAssertEqual(train().text(twentyFour), "I’m taking the 17:13 from Clarkson. Arriving at Union at 17:39.")
    }

    /// On the train, 6 min late: the expected arrival; the train keeps its scheduled name.
    func testOnTheTrainLate() {
        XCTAssertEqual(train(arrival: 45, riding: true).text(twelve), "I’m on the 5:13 PM train. Arriving at Union at 5:45 PM.")
        XCTAssertEqual(train(arrival: 45, riding: true).text(twentyFour), "I’m on the 17:13 train. Arriving at Union at 17:45.")
    }

    func testTheLinkHoldsTheTrainItsDayAndTheTwoStations() throws {
        let url = train().url
        XCTAssertEqual(url.absoluteString, "https://traintimes.ca/ride/?t=20261220-LW-1609&d=20261220&f=CL&to=UN")
        let items = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems)
        XCTAssertEqual(items.map(\.name), ["t", "d", "f", "to"], "nothing about the rider or the phone")
        XCTAssertEqual(
            NotificationLink(sharedTrain: url, today: day),
            .trip(TripKey(serviceDay: day, tripId: "20261220-LW-1609"), originId: "CL", destinationId: "UN")
        )
    }
}
