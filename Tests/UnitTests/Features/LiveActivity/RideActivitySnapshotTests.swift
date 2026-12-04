import SnapshotTesting
import SwiftUI
import XCTest
@testable import TrainTimes

/// The On board Live Activity's one card (TT-205, D93) against the Live view canvas's boards 3, 12, 13 and 15, on a light and
/// a dark Lock Screen: the Lock Screen card riding (5:32 PM), your stop next (5:38), arriving (5:42) and stale; the island
/// compact, compact arriving, minimal, expanded riding, arriving and at your stop. The system draws the island's black
/// shape and the Lock Screen's rounded card; these mock-ups stand in for them, at Apple's sizes for a 402 pt iPhone
/// (compact trailing about 52 pt, the expanded island at most 160 pt tall and 374 pt wide), so content that would be cut off
/// is cut off here too. The expanded island has the margins and the corner cut measured on a phone (TT-244, D121): the
/// card 18 pt in from its sides, 36.67 pt under its top and 13.33 pt above its bottom, and what it shows cut by a rounded
/// corner 13 pt inside its edge. The countdown is stopped at the moment the content was made.
/// Before departure (TT-178): the Lock Screen card pending, late, boarding, the departure question (TT-231, boards 31 and
/// 32: "On board?" with Yes and No once the train has left) and stale; the island compact and expanded, and asking.
/// Boarding at the platform (TT-233, D114): the card of a train the feed places at its station, before and past its time.
/// Not on it (TT-243, D120): the card of a ride that started by itself, with its pill.
/// The wrong train warning (TT-250, D127, boards 51 to 53): amber, "Wrong train?" with "I’m fine", on a ride, on a departure
/// card, over the arriving green and over Not on it; stale, the plain card; in the island expanded, compact and minimal.
final class RideActivitySnapshotTests: XCTestCase {
    @MainActor func testLockScreenLight() async throws { snap(try await lockScreen(), .light) }
    @MainActor func testLockScreenDark() async throws { snap(try await lockScreen(), .dark) }
    @MainActor func testIslandLight() async throws { snap(try await island(), .light) }
    @MainActor func testIslandDark() async throws { snap(try await island(), .dark) }
    // Before departure (TT-178, *Live-Depart-Lock* and the island's before-departure cells).
    @MainActor func testDepartureLockScreenLight() throws { snap(try departureLockScreen(), .light) }
    @MainActor func testDepartureLockScreenDark() throws { snap(try departureLockScreen(), .dark) }
    @MainActor func testDepartureIslandLight() throws { snap(try departureIsland(), .light) }
    @MainActor func testDepartureIslandDark() throws { snap(try departureIsland(), .dark) }
    // Boarding at the platform (TT-233, D114, board 5 of the Boarding boards): "Boarding" in mint over the filled pill
    // while the train stands at the station (TT-272, D140), "Departing" past its time.
    @MainActor func testBoardingLockScreenLight() throws { snap(try boardingLockScreen(), .light) }
    @MainActor func testBoardingLockScreenDark() throws { snap(try boardingLockScreen(), .dark) }
    // Union's paired platforms (TT-245, D122): counting down late, boarding past its time and late (the widest row), the
    // expanded island (the narrowest).
    @MainActor func testUnionPairLockScreenLight() throws { snap(try unionPairLockScreen(), .light) }
    @MainActor func testUnionPairLockScreenDark() throws { snap(try unionPairLockScreen(), .dark) }
    // The longest station name in 12-hour time (TT-272, D140, board 62): the line shrinks, then is cut, and never pushes
    // "Platform", "Boarding" or the pill; counting down, boarding, and boarding in the expanded island, the narrowest.
    @MainActor func testLongNameLockScreenLight() throws { snap(try longNameLockScreen(), .light) }
    @MainActor func testLongNameLockScreenDark() throws { snap(try longNameLockScreen(), .dark) }
    // The arrival wish (TT-229, D108, board 23 on the Live Activity).
    @MainActor func testArrivalWishLight() async throws { snap(try await arrivalWish(), .light) }
    @MainActor func testArrivalWishDark() async throws { snap(try await arrivalWish(), .dark) }

    // On an express (TT-232, D111, the Live view canvas's board 40): the stations it passes hollow, the bolt beside the train
    // (TT-244, D121) and after the tile in the compact island. Riding at 5:22 and 5:29 PM, arriving at 5:38:20, at Clarkson at 5:39:05.
    @MainActor func testExpressLockScreenLight() async throws { snap(try await expressLockScreen(), .light) }
    @MainActor func testExpressLockScreenDark() async throws { snap(try await expressLockScreen(), .dark) }
    @MainActor func testExpressIslandLight() async throws { snap(try await expressIsland(), .light) }
    @MainActor func testExpressIslandDark() async throws { snap(try await expressIsland(), .dark) }
    /// A ride that started by itself (TT-243, D120): the glass "Not on it" pill in the right fact's place for its first
    /// 10 min, on the Lock Screen riding and with your stop next, and in the expanded island; stale, the fact comes back.
    @MainActor func testNotOnItLight() async throws { snap(try await notOnIt(), .light) }
    @MainActor func testNotOnItDark() async throws { snap(try await notOnIt(), .dark) }
    /// The ends of the line under the open island's corner cut (TT-244, D121, boards 49 and 50): a stopping train and an
    /// express at the origin and an express at your stop in the expanded island, then the express at the origin on the
    /// Lock Screen. The train stays 10 pt inside the line, 22 pt from its left end while the bolt shows beside it.
    @MainActor func testIslandEndsLight() async throws { snap(try await islandEnds(), .light) }
    @MainActor func testIslandEndsDark() async throws { snap(try await islandEnds(), .dark) }
    /// TT-246 (D123): 95 min from your stop reads "1 h 35 min", never "95 min": in the compact island (scaled into its 48 pt,
    /// as "Departing" is), the open island and the Lock Screen card.
    @MainActor func testLongRideLight() async throws { snap(try await longRide(), .light) }
    @MainActor func testLongRideDark() async throws { snap(try await longRide(), .dark) }
    @MainActor func testWrongTrainLockScreenLight() async throws { snap(try await wrongTrainLockScreen(), .light) }
    @MainActor func testWrongTrainLockScreenDark() async throws { snap(try await wrongTrainLockScreen(), .dark) }
    @MainActor func testWrongTrainIslandLight() async throws { snap(try await wrongTrainIsland(), .light) }
    @MainActor func testWrongTrainIslandDark() async throws { snap(try await wrongTrainIsland(), .dark) }

    private struct Moment {
        let attributes: RideActivityAttributes
        let state: RideActivityAttributes.ContentState
    }

    /// The device clock the content is made on; the snapshots stop the countdown here.
    private static let deviceNow = DemoRideRig.time(17, 32)

    @MainActor
    private func moment(_ time: Date, express: Bool = false) async throws -> Moment {
        let rig = express ? await DemoRideRig.express(at: time) : await DemoRideRig.started(at: time)
        let engine = try XCTUnwrap(rig.engine)
        let state = try XCTUnwrap(RideActivityAttributes.ContentState(
            plan: rig.plan, state: try XCTUnwrap(engine.state), now: engine.now, deviceNow: Self.deviceNow,
            formatter: TimeFormatter(format: .twelveHour)
        ))
        let attributes = RideActivityAttributes(ride: DemoRide.ride(on: DemoRideRig.day), plan: rig.plan, line: DemoRide.line)
        return Moment(attributes: attributes, state: state)
    }

    /// The demo departure at `time` (TT-177): platform pending at 5:01, Platform 7 and 3 min late at 5:05, Boarding now at
    /// 5:14:30, asking "On board?" at 5:16:30 (TT-231).
    @MainActor
    private func departure(_ time: Date) throws -> Moment {
        let day = DepartureRig.day
        let session = DemoDeparture.Session(day: day, clock: TestClock(now: time))
        let live = try XCTUnwrap(session.departure(at: time).flatMap { LiveDeparture($0, now: time) })
        let state = RideActivityAttributes.ContentState(
            departure: live, from: session.route.from.name, now: time, deviceNow: Self.deviceNow,
            formatter: TimeFormatter(format: .twelveHour)
        )
        let attributes = RideActivityAttributes(ride: DemoRide.ride(on: day), plan: DemoRide.plan(on: day), line: DemoRide.line)
        return Moment(attributes: attributes, state: state)
    }

    /// The 5:13 PM train standing at its platform at `time` (TT-233, D114): GO's train feed places it 150 m from the
    /// station 10 s ago, Platform 7 posted, `delay` min late. Boarding, also past its time. With `stands` false no feed
    /// places it: it counts down. `origin` is the station the line names (TT-272).
    @MainActor
    private func standing(
        _ time: Date, delay: Int = 0, platform: String = "7", stands: Bool = true, from origin: String = DemoRide.route.from.name
    ) throws -> Moment {
        let day = DepartureRig.day
        let scheduled = DepartureRig.time(17, 13)
        let expected = scheduled.addingTimeInterval(TimeInterval(delay * 60))
        let train = Departure(
            trip: Trip(
                key: TripKey(serviceDay: day, tripId: DemoRide.tripId), scheduledDeparture: scheduled,
                scheduledArrival: scheduled.addingTimeInterval(30 * 60), platform: .published(platform), tags: []
            ),
            status: delay > 0 ? .delayed(minutes: delay, reportedAt: time) : .onTime,
            expectedDeparture: expected,
            expectedArrival: expected.addingTimeInterval(30 * 60),
            originFix: stands ? OriginFix(metres: 150, reportedAt: time.addingTimeInterval(-10)) : nil
        )
        let live = try XCTUnwrap(LiveDeparture(train, now: time))
        let state = RideActivityAttributes.ContentState(
            departure: live, from: origin, now: time, deviceNow: Self.deviceNow, formatter: TimeFormatter(format: .twelveHour)
        )
        let attributes = RideActivityAttributes(ride: DemoRide.ride(on: day), plan: DemoRide.plan(on: day), line: DemoRide.line)
        return Moment(attributes: attributes, state: state)
    }

    // MARK: Lock Screen

    @MainActor
    private func lockScreen() async throws -> some View {
        let riding = try await moment(DemoRideRig.time(17, 32))
        let next = try await moment(DemoRideRig.time(17, 38))
        let arriving = try await moment(DemoRideRig.time(17, 42, 20))
        return VStack(spacing: 14) {
            lockCard(riding, isStale: false)
            lockCard(next, isStale: false)
            lockCard(arriving, isStale: false)
            lockCard(riding, isStale: true)
            Spacer()
        }
        .padding(.top, 120)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    @MainActor
    private func expressLockScreen() async throws -> some View {
        let early = try await moment(DemoRideRig.time(17, 22), express: true)
        let riding = try await moment(DemoRideRig.time(17, 29), express: true)
        let arriving = try await moment(DemoRideRig.time(17, 38, 20), express: true)
        let there = try await moment(DemoRideRig.time(17, 39, 5), express: true)
        return VStack(spacing: 14) {
            lockCard(early, isStale: false)
            lockCard(riding, isStale: false)
            lockCard(arriving, isStale: false)
            lockCard(there, isStale: false)
            Spacer()
        }
        .padding(.top, 120)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// Before departure: pending, late, boarding, the question once it has left (TT-231), and stale.
    @MainActor
    private func departureLockScreen() throws -> some View {
        let pending = try departure(DepartureRig.time(17, 1))
        let late = try departure(DepartureRig.time(17, 5))
        let boarding = try departure(DepartureRig.time(17, 14, 30))
        let asking = try departure(DepartureRig.time(17, 16, 30))
        return VStack(spacing: 14) {
            lockCard(pending, isStale: false)
            lockCard(late, isStale: false)
            lockCard(boarding, isStale: false)
            lockCard(asking, isStale: false)
            lockCard(late, isStale: true)
            Spacer()
        }
        .padding(.top, 120)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// Boarding at the platform (TT-233, D114): on the Lock Screen at its platform 15 min before ("14 min"), past its time
    /// ("Departing") and late past its time ("Departing" beside "3 min late", the widest row); then "Departing" in the
    /// compact island and the late card in the expanded island, the narrowest. The Platform number is mint in each card.
    @MainActor
    private func boardingLockScreen() throws -> some View {
        let early = try standing(DepartureRig.time(16, 58, 10))
        let departing = try standing(DepartureRig.time(17, 14, 10))
        let late = try standing(DepartureRig.time(17, 17, 10), delay: 3)
        return VStack(spacing: 14) {
            lockCard(early, isStale: false)
            lockCard(departing, isStale: false)
            lockCard(late, isStale: false)
            compact(departing)
            expanded(late)
            Spacer()
        }
        .padding(.top, 60)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// Union's pair in the pill (TT-245, D122): counting down 3 min late 18 min before, standing past its time and late
    /// ("Departing" beside "3 min late" and "12/13", the widest row), and the same card in the expanded island.
    @MainActor
    private func unionPairLockScreen() throws -> some View {
        let counting = try standing(DepartureRig.time(16, 58, 10), delay: 3, platform: "12/13", stands: false)
        let late = try standing(DepartureRig.time(17, 17, 10), delay: 3, platform: "12/13")
        return VStack(spacing: 14) {
            lockCard(counting, isStale: false)
            lockCard(late, isStale: false)
            expanded(late)
            Spacer()
        }
        .padding(.top, 60)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// "5:13 PM from Allandale Waterfront" (TT-272, D140): counting down 18 min before with no feed, standing at Platform 1,
    /// and the same in the expanded island.
    @MainActor
    private func longNameLockScreen() throws -> some View {
        let origin = "Allandale Waterfront GO"
        let counting = try standing(DepartureRig.time(16, 55, 10), platform: "1", stands: false, from: origin)
        let boarding = try standing(DepartureRig.time(17, 6, 10), platform: "1", from: origin)
        return VStack(spacing: 14) {
            lockCard(counting, isStale: false)
            lockCard(boarding, isStale: false)
            expanded(boarding)
            Spacer()
        }
        .padding(.top, 60)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// At your stop: "Now", then the wish in its place, and the longest wishes with their emoji (TT-249, D126), the widest
    /// in a ride that started by itself, which shows no "Not on it" at your stop; the compact island keeps "Now", the
    /// expanded island shows the widest wish.
    @MainActor
    private func arrivalWish() async throws -> some View {
        let there = try await moment(DemoRideRig.time(17, 43, 5))
        func with(_ id: String, undoable: Bool = false) -> Moment {
            var state = there.state
            state.wish = ArrivalWish(id: id, period: .evening).text
            state.undoable = undoable
            return Moment(attributes: there.attributes, state: state)
        }
        return VStack(spacing: 14) {
            lockCard(there, isStale: false)
            lockCard(with("enjoyEvening"), isStale: false)
            lockCard(with("goodEvening", undoable: true), isStale: false)
            lockCard(with("enjoyAfternoon"), isStale: false)
            compact(with("enjoyEvening"))
            expanded(with("goodEvening"))
            Spacer()
        }
        .padding(.top, 60)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    @MainActor
    private func notOnIt() async throws -> some View {
        func undoable(_ moment: Moment) -> Moment {
            var state = moment.state
            state.undoable = true
            return Moment(attributes: moment.attributes, state: state)
        }
        let riding = undoable(try await moment(DemoRideRig.time(17, 32)))
        let next = undoable(try await moment(DemoRideRig.time(17, 38)))
        return VStack(spacing: 14) {
            lockCard(riding, isStale: false)
            lockCard(next, isStale: false)
            lockCard(riding, isStale: true)
            expanded(riding)
            Spacer()
        }
        .padding(.top, 60)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// The demo's warning on `moment`'s card: the train does not stop at Clarkson, next stop Oakville at 5:35 PM.
    @MainActor
    private func wrong(_ moment: Moment, undoable: Bool = false) -> Moment {
        var state = moment.state
        state.wrong = DemoRide.wrongTrainWarning(for: DemoRide.ride(on: DemoRideRig.day))
            .card(formatter: TimeFormatter(format: .twelveHour), beat: 1)
        if undoable { state.undoable = true }
        return Moment(attributes: moment.attributes, state: state)
    }

    /// On a ride (board 52), on the alerted train's card once it left (board 51), over arriving's green and over Not on it,
    /// then stale: the ride's plain card.
    @MainActor
    private func wrongTrainLockScreen() async throws -> some View {
        let riding = wrong(try await moment(DemoRideRig.time(17, 32)))
        let departed = wrong(try departure(DepartureRig.time(17, 16, 30)))
        let arriving = wrong(try await moment(DemoRideRig.time(17, 42, 20)))
        let undoable = wrong(try await moment(DemoRideRig.time(17, 34)), undoable: true)
        return VStack(spacing: 14) {
            lockCard(riding, isStale: false)
            lockCard(departed, isStale: false)
            lockCard(arriving, isStale: false)
            lockCard(undoable, isStale: false)
            lockCard(riding, isStale: true)
            Spacer()
        }
        .padding(.top, 60)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// The island (board 53): compact with the amber mark, minimal, and expanded with the question in amber.
    @MainActor
    private func wrongTrainIsland() async throws -> some View {
        let riding = wrong(try await moment(DemoRideRig.time(17, 32)))
        let departed = wrong(try departure(DepartureRig.time(17, 16, 30)))
        return VStack(spacing: 18) {
            compact(riding)
            HStack(spacing: 8) {
                Capsule().fill(.black).frame(width: 126, height: 37)
                RideActivityMinimal(attributes: riding.attributes, state: riding.state)
                    .frame(width: 37, height: 37)
                    .background(.black, in: Circle())
            }
            expanded(riding)
            expanded(departed)
            Spacer()
        }
        .padding(.top, 11)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// The card as the Lock Screen draws an activity: its background tint behind it, rounded.
    @MainActor
    private func lockCard(_ moment: Moment, isStale: Bool) -> some View {
        RideActivityLockView(attributes: moment.attributes, state: moment.state, isStale: isStale)
            .background(RideActivityLockView.background(moment.state, isStale: isStale))
            .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    // MARK: Dynamic Island

    @MainActor
    private func island() async throws -> some View {
        let riding = try await moment(DemoRideRig.time(17, 32))
        let arriving = try await moment(DemoRideRig.time(17, 42, 20))
        let there = try await moment(DemoRideRig.time(17, 43, 5))
        return VStack(spacing: 18) {
            compact(riding)
            compact(arriving)
            HStack(spacing: 8) {
                Capsule().fill(.black).frame(width: 126, height: 37)
                RideActivityTile(attributes: riding.attributes, size: .minimal)
                    .frame(width: 37, height: 37)
                    .background(.black, in: Circle())
            }
            expanded(riding)
            expanded(arriving)
            expanded(there)
            Spacer()
        }
        .padding(.top, 11)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// The demo ride with 95 min to your stop, as a long ride (Union to Niagara Falls) reads early on.
    @MainActor
    private func longRide() async throws -> some View {
        let riding = try await moment(DemoRideRig.time(17, 32))
        var state = riding.state
        state.minutes = TimeFormatter.duration(minutes: 95)
        let long = Moment(attributes: riding.attributes, state: state)
        return VStack(spacing: 18) {
            compact(long)
            expanded(long)
            lockCard(long, isStale: false)
            Spacer()
        }
        .padding(.top, 11)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// The train at the origin (`position` 0; the demo rigs start past it) and an express at your stop.
    @MainActor
    private func islandEnds() async throws -> some View {
        func atOrigin(_ moment: Moment) -> Moment {
            var state = moment.state
            state.position = 0
            return Moment(attributes: moment.attributes, state: state)
        }
        let stopping = atOrigin(try await moment(DemoRideRig.time(17, 32)))
        let express = atOrigin(try await moment(DemoRideRig.time(17, 29), express: true))
        let there = try await moment(DemoRideRig.time(17, 39, 5), express: true)
        return VStack(spacing: 18) {
            expanded(stopping)
            expanded(express)
            expanded(there)
            lockCard(express, isStale: false)
            Spacer()
        }
        .padding(.top, 11)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    @MainActor
    private func expressIsland() async throws -> some View {
        let riding = try await moment(DemoRideRig.time(17, 29), express: true)
        let arriving = try await moment(DemoRideRig.time(17, 38, 20), express: true)
        return VStack(spacing: 18) {
            compact(riding)
            compact(arriving)
            expanded(riding)
            expanded(arriving)
            Spacer()
        }
        .padding(.top, 11)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// Before departure: compact pending, late and asking (the mint train glyph), expanded pending, late, boarding and
    /// asking.
    @MainActor
    private func departureIsland() throws -> some View {
        let pending = try departure(DepartureRig.time(17, 1))
        let late = try departure(DepartureRig.time(17, 5))
        let boarding = try departure(DepartureRig.time(17, 14, 30))
        let asking = try departure(DepartureRig.time(17, 16, 30))
        return VStack(spacing: 18) {
            compact(pending)
            compact(late)
            compact(asking)
            expanded(pending)
            expanded(late)
            expanded(boarding)
            expanded(asking)
            Spacer()
        }
        .padding(.top, 11)
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Wallpaper())
    }

    /// The compact island: the tile (and an express ride's bolt) left of the camera, the minutes right of it.
    @MainActor
    private func compact(_ moment: Moment) -> some View {
        let style = RideActivityStyle.island(moment.state, isStale: false)
        return HStack(spacing: 0) {
            RideActivityCompactLeading(attributes: moment.attributes, state: moment.state, style: style)
            Spacer(minLength: 126)
            RideActivityCompactTrailing(state: moment.state, style: style)
                .frame(maxWidth: 52, alignment: .trailing)
            .clipped()
        }
        .padding(.horizontal, 8)
        .frame(height: 37)
        .fixedSize()
        .background(.black, in: Capsule())
    }

    /// The expanded island as the widget fills it: the card in the bottom region, under the camera's row, with the margins
    /// measured on a phone (TT-244, D121).
    @MainActor
    private func expanded(_ moment: Moment) -> some View {
        RideActivityExpanded(attributes: moment.attributes, state: moment.state, style: .island(moment.state, isStale: false))
            .padding(.horizontal, 18)
            .padding(.top, 36.67)
            .padding(.bottom, 13.33)
            .expandedIsland()
    }

    /// A plain Lock Screen wallpaper, light or dark.
    private struct Wallpaper: View {
        @Environment(\.colorScheme) private var colorScheme

        var body: some View {
            LinearGradient(
                colors: colorScheme == .dark
                    ? [Color(white: 0.16), Color(white: 0.05)]
                    : [Color(red: 0.78, green: 0.86, blue: 0.95), Color(red: 0.93, green: 0.90, blue: 0.86)],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()
        }
    }

    @MainActor
    private func snap(_ content: some View, _ style: UIUserInterfaceStyle, testName: String = #function, line: UInt = #line) {
        let view = content.environment(\.rideActivityPausedAt, Self.deviceNow)
        let failure = verifySnapshot(
            of: view,
            as: .image(
                perceptualPrecision: 0.98,
                layout: .device(config: .iPhone17Pro),
                traits: UITraitCollection(userInterfaceStyle: style)
            ),
            file: #filePath,
            testName: testName,
            line: line
        )
        if let failure {
            XCTFail(failure.replacingOccurrences(of: "\n", with: " | "), line: line)
        }
    }
}

private extension View {
    /// The expanded island's black shape, cut at its 160 pt maximum, and what it shows cut by a rounded corner 13 pt inside
    /// its edge, as iOS does (TT-244, D121: measured on a phone, not documented).
    func expandedIsland() -> some View {
        // Its own height up to 160 pt, the rest cut off; the inner cut concentric with the 44 pt shape.
        frame(maxHeight: 160, alignment: .top)
            .fixedSize(horizontal: false, vertical: true)
            .mask { RoundedRectangle(cornerRadius: 31, style: .continuous).padding(13) }
            .background(.black, in: RoundedRectangle(cornerRadius: 44, style: .continuous))
    }
}
