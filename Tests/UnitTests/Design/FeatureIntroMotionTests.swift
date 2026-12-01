import XCTest
@testable import TrainTimes

/// The feature intros' players (TT-262, D134): the three-step page's `IntroSteps` (3 s a step from 300 ms, looping, a tap a
/// step, a hold a pause, nothing by itself when it does not play) and Settings' film, `FilmRound` (one round, then the
/// resting slide; a swipe or a return holds one).
final class FeatureIntroMotionTests: XCTestCase {
    private let landed = Date(timeIntervalSinceReferenceDate: 800_000_000)

    private func at(_ seconds: TimeInterval) -> Date { landed.addingTimeInterval(seconds) }

    // MARK: The three steps

    func testTheStepsWaitThenPlayThreeSecondsEachAndLoop() {
        let steps = IntroSteps(landedAt: landed, plays: true)
        XCTAssertEqual(steps.position(at: at(0.1)), .init(step: 0, progress: 0, previous: nil, fadeIn: 1), "300 ms before the first")
        XCTAssertEqual(steps.position(at: at(0.3 + 1.5)).step, 0)
        XCTAssertEqual(steps.position(at: at(0.3 + 1.5)).progress, 0.5, accuracy: 0.001)

        let second = steps.position(at: at(0.3 + 3.1))
        XCTAssertEqual(second.step, 1)
        XCTAssertEqual(second.previous, 0, "the first 200 ms cross-fade from the step before")
        XCTAssertEqual(second.fadeIn, 0.5, accuracy: 0.01)
        XCTAssertNil(steps.position(at: at(0.3 + 3.3)).previous)

        XCTAssertEqual(steps.position(at: at(0.3 + 7)).step, 2)
        let round = steps.position(at: at(0.3 + 9.1))
        XCTAssertEqual(round.step, 0, "it loops")
        XCTAssertEqual(round.previous, 2)
    }

    func testATapMovesAStepAtOnceAndPlaysOnFromThere() {
        var steps = IntroSteps(landedAt: landed, plays: true)
        steps.next(at: at(1))
        XCTAssertTrue(steps.byHand)
        XCTAssertEqual(steps.position(at: at(1)).step, 1)
        XCTAssertEqual(steps.position(at: at(1)).previous, 0, "fading in over the step that showed")
        XCTAssertEqual(steps.position(at: at(1.1)).fadeIn, 0.5, accuracy: 0.01)
        XCTAssertNil(steps.position(at: at(1.25)).previous)
        XCTAssertEqual(steps.position(at: at(4.1)).step, 2, "3 s from the tap")

        steps.next(at: at(4.5))
        XCTAssertEqual(steps.position(at: at(4.5)).step, 0, "the last goes round to the first")
    }

    func testTheLeftHalfGoesBackAndRestartsTheFirst() {
        var steps = IntroSteps(step: 2, landedAt: landed, plays: true)
        steps.previous(at: at(1))
        XCTAssertEqual(steps.position(at: at(1)).step, 1)
        steps.previous(at: at(2))
        steps.previous(at: at(2.5))
        let first = steps.position(at: at(2.5))
        XCTAssertEqual(first.step, 0)
        XCTAssertEqual(first.progress, 0, "the first again from its start")
    }

    func testAHoldPausesTheSceneAndTheBar() {
        var steps = IntroSteps(landedAt: landed, plays: true)
        steps.pause(at: at(1.8))
        XCTAssertTrue(steps.isPaused)
        XCTAssertEqual(steps.position(at: at(10)), steps.position(at: at(1.8)))
        steps.resume(at: at(10))
        XCTAssertFalse(steps.isPaused)
        XCTAssertEqual(steps.position(at: at(10)).progress, 0.5, accuracy: 0.001, "on from where it stopped")
        XCTAssertEqual(steps.position(at: at(10 + 1.6)).step, 1)
        XCTAssertFalse(steps.byHand, "a hold is not a step by hand")
    }

    func testStepsSeenCountsWhatTheClockAndTheTapsShowed() {
        var steps = IntroSteps(landedAt: landed, plays: true)
        XCTAssertEqual(steps.stepsSeen(at: at(1)), 1)
        XCTAssertEqual(steps.stepsSeen(at: at(0.3 + 3.5)), 2)
        XCTAssertEqual(steps.stepsSeen(at: at(0.3 + 30)), 3)

        steps = IntroSteps(landedAt: landed, plays: true)
        steps.next(at: at(1))
        steps.next(at: at(1.5))
        XCTAssertEqual(steps.stepsSeen(at: at(2)), 3)
    }

    /// Reduce Motion and snapshots: each step is its last frame and only a tap moves it.
    func testWhenItDoesNotPlayEachStepIsItsLastFrame() {
        var steps = IntroSteps(step: 1, landedAt: landed, plays: false)
        XCTAssertEqual(steps.position(at: at(60)), .init(step: 1, progress: 1, previous: nil, fadeIn: 1))
        steps.next(at: at(61))
        XCTAssertEqual(steps.position(at: at(61)), .init(step: 2, progress: 1, previous: nil, fadeIn: 1), "no cross-fade")
        steps.pause(at: at(62))
        XCTAssertFalse(steps.isPaused)
        XCTAssertEqual(steps.stepsSeen(at: at(100)), 2)
    }

    /// The first turn's sheet (TT-265, D135): the three steps play once and rest on the last frame of the last.
    func testStepsThatDoNotLoopRestOnTheLastFrame() {
        var steps = IntroSteps(landedAt: landed, plays: true, loops: false)
        XCTAssertEqual(steps.position(at: at(0.3 + 7.5)).step, 2)
        XCTAssertEqual(steps.position(at: at(0.3 + 9.1)), .init(step: 2, progress: 1, previous: nil, fadeIn: 1), "no round")
        XCTAssertEqual(steps.position(at: at(60)), .init(step: 2, progress: 1, previous: nil, fadeIn: 1))
        XCTAssertEqual(steps.stepsSeen(at: at(60)), 3)

        steps.next(at: at(61))
        XCTAssertEqual(steps.position(at: at(61)).step, 2, "the right half plays the last again")
        XCTAssertEqual(steps.position(at: at(61)).progress, 0)
        XCTAssertNil(steps.position(at: at(61)).previous, "no cross-fade over itself")
        steps.previous(at: at(62))
        XCTAssertEqual(steps.position(at: at(62)).step, 1)
    }

    // MARK: The film

    func testTheFilmPlaysOneRoundThenRests() {
        let film = FilmRound(count: 2, arrivedAt: landed, plays: true)
        XCTAssertTrue(film.isPlaying(at: at(1)))
        XCTAssertEqual(film.position(at: at(0.1), resting: 1).slide, 0)
        XCTAssertFalse(film.position(at: at(0.1), resting: 1).isResting)
        XCTAssertEqual(film.position(at: at(0.3 + 2), resting: 1).slide, 0)

        let second = film.position(at: at(0.3 + 4.6), resting: 1)
        XCTAssertEqual(second.slide, 1)
        XCTAssertEqual(second.previous, 0)
        XCTAssertEqual(second.direction, 0, "a cross-fade")

        let rest = film.position(at: at(0.3 + 9 + 1), resting: 1)
        XCTAssertTrue(rest.isResting)
        XCTAssertEqual(rest.slide, 1)
        XCTAssertNil(rest.previous)
        XCTAssertFalse(film.isPlaying(at: at(0.3 + 9 + 1)))
        XCTAssertEqual(film.motionEnds(at: at(0.3 + 9 + 1)), 0)
        XCTAssertEqual(film.motionEnds(at: at(0.3)), 9.5, accuracy: 0.001)
    }

    func testTheRoundEndsOnTheFeatureNotSetUp() {
        let film = FilmRound(count: 2, arrivedAt: landed, plays: true)
        let ending = film.position(at: at(0.3 + 9.1), resting: 0)
        XCTAssertEqual(ending.slide, 0)
        XCTAssertEqual(ending.previous, 1, "it fades back from the last slide")
        XCTAssertEqual(film.position(at: at(0.3 + 10), resting: 0), .init(
            slide: 0, progress: 1, previous: nil, fadeIn: 1, direction: 0, isResting: true
        ))
    }

    func testASwipeSlidesTheNextInAndHoldsIt() {
        var film = FilmRound(count: 2, arrivedAt: landed, plays: true)
        XCTAssertTrue(film.swipe(by: 1, at: at(2), resting: 0))
        let coming = film.position(at: at(2.1), resting: 0)
        XCTAssertEqual(coming.slide, 1)
        XCTAssertEqual(coming.previous, 0)
        XCTAssertEqual(coming.direction, 1, "from the right")
        XCTAssertFalse(film.isPlaying(at: at(3)), "the round stops for this visit")
        XCTAssertEqual(film.position(at: at(20), resting: 0).slide, 1)
        XCTAssertEqual(film.motionEnds(at: at(2.6)), 0)

        XCTAssertFalse(film.swipe(by: 1, at: at(21), resting: 0), "no slide past the last")
        XCTAssertTrue(film.swipe(by: -1, at: at(22), resting: 0))
        XCTAssertEqual(film.position(at: at(22.1), resting: 0).direction, -1)
        XCTAssertEqual(film.position(at: at(30), resting: 0).slide, 0)
    }

    func testBackFromAPageItRestsThereAndAnArrivalPlaysAgain() {
        var film = FilmRound(count: 2, arrivedAt: landed, plays: true)
        film.hold(1)
        XCTAssertEqual(film.position(at: at(1), resting: 0), .init(
            slide: 1, progress: 1, previous: nil, fadeIn: 1, direction: 0, isResting: true
        ), "no slide-in")
        XCTAssertEqual(film.motionEnds(at: at(1)), 0)

        film.arrive(at: at(60), plays: true)
        XCTAssertTrue(film.isPlaying(at: at(61)))
        XCTAssertEqual(film.position(at: at(61), resting: 0).slide, 0)
    }

    /// Reduce Motion and snapshots: the film rests from the start.
    func testWhenItDoesNotPlayTheFilmRestsAtOnce() {
        var film = FilmRound(count: 2, arrivedAt: landed, plays: true)
        film.arrive(at: at(5), plays: false)
        XCTAssertFalse(film.isPlaying(at: at(5)))
        XCTAssertEqual(film.motionEnds(at: at(5)), 0)
        XCTAssertEqual(film.position(at: at(5), resting: 1).slide, 1)
        XCTAssertTrue(film.position(at: at(5), resting: 1).isResting)
    }
}
