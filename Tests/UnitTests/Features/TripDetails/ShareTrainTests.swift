import XCTest
@testable import TrainTimes

private final class BundleToken {}

/// Share my train (TT-291, D160): which train the header's share button sends, and when there is none (a train that has
/// left, a cancelled one, a past day's, a ride at your stop), and its two events.
@MainActor
final class ShareTrainTests: XCTestCase {
    private let formatter = TimeFormatter(format: .twelveHour)

    override func tearDown() async throws {
        Analytics.tracker = nil
        try await super.tearDown()
    }

    /// Thu 7:21 AM, the 7:32 AM from Oakville: the words before the ride, with the timetable's arrival.
    func testTheNextTrainSharesBeforeTheRide() async throws {
        let model = try await TripDetailsViewModel.loadedFixture()
        let train = try XCTUnwrap(model.sharedTrain())
        XCTAssertFalse(train.isRiding)
        XCTAssertEqual(train.text(formatter), "I’m taking the 7:32 AM from Oakville. Arriving at Union at 8:12 AM.")
        XCTAssertEqual(train.url.absoluteString, "https://traintimes.ca/ride/?t=LW-0732-20261105&d=20261105&f=OA&to=UN")
    }

    /// 9 min late: the expected arrival, under the train's scheduled name.
    func testALateTrainSharesItsExpectedArrival() async throws {
        let model = try await TripDetailsViewModel.loadedFixture(.delayed)
        let train = try XCTUnwrap(model.sharedTrain())
        XCTAssertEqual(train.text(formatter), "I’m taking the 7:32 AM from Oakville. Arriving at Union at 8:21 AM.")
    }

    func testNoShareForATrainThatLeftOrIsCancelled() async throws {
        let departed = try await TripDetailsViewModel.departedFixture()
        XCTAssertNil(departed.sharedTrain(), "left at 7:43 AM")
        let cancelled = try await TripDetailsViewModel.loadedFixture(.cancelled)
        XCTAssertNil(cancelled.sharedTrain())
        let next = try await TripDetailsViewModel.loadedFixture(.cancelled, tripId: "LW-0758-20261105")
        XCTAssertNotNil(next.sharedTrain())
    }

    /// Friday morning, Thursday's 7:58 AM: a past day's train.
    func testNoShareForAPastDaysTrain() async throws {
        let repository = try FixtureScheduleRepository(bundle: Bundle(for: BundleToken.self))
        let model = TripDetailsViewModel(
            route: repository.route, key: TripKey(serviceDay: repository.serviceDay, tripId: "LW-0758-20261105"),
            repository: repository, clock: FixedClock(now: repository.serviceDay.adding(days: 1).date(hour: 7, minute: 0))
        )
        await model.load()
        XCTAssertNotNil(model.departure)
        XCTAssertNil(model.sharedTrain())
    }

    /// The demo ride, Union to Clarkson: the words on the train with your stop's expected time, until the train is there.
    func testTheRideSharesFromTheTrainUntilYourStop() async throws {
        let rig = await DemoRideRig.started(at: DemoRideRig.time(17, 32))
        let model = rig.tripDetails()
        let train = try XCTUnwrap(model.sharedTrain())
        XCTAssertTrue(train.isRiding)
        let engine = try XCTUnwrap(rig.engine)
        let times = try XCTUnwrap(RideTimes(plan: try XCTUnwrap(engine.plan), state: try XCTUnwrap(engine.state)))
        XCTAssertEqual(
            train.text(formatter),
            "I’m on the 5:13 PM train. Arriving at Clarkson at \(formatter.time(times.time(at: times.last)))."
        )
        XCTAssertEqual(train.originId, "UN")
        XCTAssertEqual(train.destinationId, "CL")

        rig.drive(to: DemoRideRig.time(17, 43, 5))
        XCTAssertTrue(model.isRiding)
        XCTAssertNil(model.sharedTrain(), "at your stop there is nothing left to share")
    }

    /// `train_share_opened` at the tap, `train_shared` only when the sheet says it was sent; no station, line or trip.
    func testTheTapAndTheSendAreCounted() async throws {
        let recorder = RecordingAnalytics.install()
        let model = try await TripDetailsViewModel.loadedFixture()
        let train = try XCTUnwrap(model.sharedTrain())
        model.shareOpened(train)
        model.shareFinished(train, completed: false)
        XCTAssertEqual(recorder.events, [AnalyticsEvent("train_share_opened", ["surface": .string("trip"), "riding": .bool(false)])])
        model.shareFinished(train, completed: true)
        XCTAssertEqual(recorder.events.last, AnalyticsEvent("train_shared", ["surface": .string("trip")]))

        let ride = await DemoRideRig.started().tripDetails()
        ride.shareOpened(try XCTUnwrap(ride.sharedTrain()))
        XCTAssertEqual(recorder.events.last, AnalyticsEvent("train_share_opened", ["surface": .string("ride"), "riding": .bool(true)]))
    }
}
