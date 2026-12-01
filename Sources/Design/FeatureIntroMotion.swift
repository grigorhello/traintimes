import SwiftUI

// How a feature is introduced (TT-262, D134): the three-step page plays its steps from the clock, and Settings' film plays
// one round of the features' scenes when the tab shows. Both are plain values the views draw from the clock, so a redraw
// never restarts them and the tests move them with a date.

extension EnvironmentValues {
    /// False in the unit test host, so snapshots draw the film at rest and each step at its last frame, nothing playing by
    /// itself (as `\.playsEntranceMotion`). UI tests run the app on its own and play them.
    @Entry var playsFeatureIntros: Bool = IntroHost.plays
}

/// The unit test bundle is not loaded into this run of the app.
private enum IntroHost {
    static let plays = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil
}

/// The three-step page's player: 3 s a step, looping, from 300 ms after the page lands. A tap moves a step at once (the
/// same 200 ms cross-fade), a hold pauses the scene and the bar. With `plays` false (Reduce Motion, snapshots) nothing moves
/// by itself and each step is its last frame, moved by tap. With `loops` false (the first turn's sheet, TT-265, D135) the
/// last step plays once and rests on its last frame, and the right half never goes round to the first.
struct IntroSteps: Equatable, Sendable {
    static let stepLength: TimeInterval = 3
    static let startDelay: TimeInterval = 0.3
    static let fade: TimeInterval = 0.2

    /// Where the page stands at a moment: the step, how far its scene has played (0 to 1) and, in the first 200 ms of a
    /// step, the step it cross-fades from.
    struct Position: Equatable {
        let step: Int
        let progress: Double
        let previous: Int?
        /// 0 to 1 while the new step fades in over `previous`.
        let fadeIn: Double
    }

    let count: Int
    let plays: Bool
    let loops: Bool
    /// The step the current run started from, and when it started (the landing plus the delay, or the last tap).
    private(set) var anchorStep: Int
    private(set) var anchor: Date
    /// The step that was showing when the rider moved one, which the new step fades in over.
    private(set) var movedFrom: Int?
    /// Set while a finger holds the stage.
    private(set) var pausedAt: Date?
    /// The rider moved a step (`feature_intro_closed`'s `by_hand`).
    private(set) var byHand = false
    private var seen: Set<Int>

    init(count: Int = 3, step: Int = 0, landedAt: Date, plays: Bool, loops: Bool = true) {
        self.count = count
        self.plays = plays
        self.loops = loops
        anchorStep = min(max(step, 0), count - 1)
        anchor = landedAt.addingTimeInterval(plays ? Self.startDelay : 0)
        seen = [anchorStep]
    }

    var isPaused: Bool { pausedAt != nil }

    func position(at now: Date) -> Position {
        guard plays else { return Position(step: anchorStep, progress: 1, previous: nil, fadeIn: 1) }
        let elapsed = max(0, (pausedAt ?? now).timeIntervalSince(anchor))
        let whole = Int(elapsed / Self.stepLength)
        let into = elapsed - Double(whole) * Self.stepLength
        if !loops, anchorStep + whole >= count {
            return Position(step: count - 1, progress: 1, previous: nil, fadeIn: 1)
        }
        let step = (anchorStep + whole) % count
        let previous: Int? = whole == 0 ? movedFrom : (step - 1 + count) % count
        guard let previous, into < Self.fade else {
            return Position(step: step, progress: into / Self.stepLength, previous: nil, fadeIn: 1)
        }
        return Position(step: step, progress: into / Self.stepLength, previous: previous, fadeIn: into / Self.fade)
    }

    /// The right half: the next step, from its start (the last one goes round to the first, or plays again when the
    /// steps do not loop).
    mutating func next(at now: Date) {
        let step = position(at: now).step
        move(to: loops ? (step + 1) % count : min(step + 1, count - 1), at: now)
    }

    /// The left half: the step before, or the first again from its start.
    mutating func previous(at now: Date) { move(to: max(0, position(at: now).step - 1), at: now) }

    private mutating func move(to step: Int, at now: Date) {
        seen.formUnion(played(at: now))
        let from = position(at: now).step
        movedFrom = plays && from != step ? from : nil
        anchorStep = step
        anchor = now
        if pausedAt != nil { pausedAt = now }
        byHand = true
        seen.insert(step)
    }

    mutating func pause(at now: Date) {
        guard plays, pausedAt == nil else { return }
        pausedAt = now
    }

    mutating func resume(at now: Date) {
        guard let pausedAt else { return }
        anchor = anchor.addingTimeInterval(now.timeIntervalSince(pausedAt))
        self.pausedAt = nil
    }

    /// How many of the steps the rider has seen by `now` (`feature_intro_closed`'s `steps_seen`, 1 to 3).
    func stepsSeen(at now: Date) -> Int { seen.union(played(at: now)).count }

    /// The steps the clock has shown since the last move.
    private func played(at now: Date) -> Set<Int> {
        guard plays else { return [anchorStep] }
        let elapsed = max(0, (pausedAt ?? now).timeIntervalSince(anchor))
        let shown = min(count, Int(elapsed / Self.stepLength) + 1)
        return Set((0 ..< shown).map { loops ? (anchorStep + $0) % count : min(anchorStep + $0, count - 1) })
    }
}

/// Settings' film: one round of the features' scenes when the tab shows (about 4.5 s a feature, from 300 ms, slides
/// cross-fading), then it rests on the first feature that is not set up, or on the first. A swipe or a page the rider came
/// back from holds a slide for the rest of the visit. It never loops; with `plays` false (Reduce Motion, snapshots) it
/// rests from the start.
struct FilmRound: Equatable, Sendable {
    static let slideLength: TimeInterval = 4.5
    static let startDelay: TimeInterval = 0.3
    /// The cross-fade, on `TTMotion.cross`, and the swipe's slide.
    static let fade: TimeInterval = 0.5

    struct Position: Equatable {
        let slide: Int
        let progress: Double
        let previous: Int?
        /// 0 to 1 (a little past on the spring) while the new slide comes in over `previous`.
        let fadeIn: Double
        /// The new slide comes in from the side the swipe sent it: 1 from the right, -1 from the left, 0 a cross-fade.
        let direction: Int
        /// The round is over (or never played): the film shows its resting slide or the one held.
        let isResting: Bool
    }

    let count: Int
    private(set) var plays: Bool
    private(set) var arrivedAt: Date
    /// The slide a swipe or a return holds, and when it was taken, for the slide-in.
    private(set) var held: Int?
    private var heldAt: Date?
    private var heldFrom: Int?
    private var heldDirection = 0

    init(count: Int, arrivedAt: Date, plays: Bool) {
        self.count = count
        self.arrivedAt = arrivedAt
        self.plays = plays
    }

    /// The round plays at `now` (it has not ended and nothing holds a slide).
    func isPlaying(at now: Date) -> Bool {
        guard plays, held == nil else { return false }
        return now.timeIntervalSince(arrivedAt) - Self.startDelay < Self.slideLength * Double(count)
    }

    /// Seconds until the film stands still: the rest of the round and its last cross-fade, or of a swipe's slide-in; 0
    /// once still.
    func motionEnds(at now: Date) -> TimeInterval {
        guard plays else { return 0 }
        if held != nil {
            guard let heldAt, heldFrom != nil else { return 0 }
            return max(0, Self.fade - now.timeIntervalSince(heldAt))
        }
        let end = Self.startDelay + Self.slideLength * Double(count) + Self.fade
        return max(0, end - now.timeIntervalSince(arrivedAt))
    }

    func position(at now: Date, resting: Int) -> Position {
        if let held {
            let since = heldAt.map { now.timeIntervalSince($0) } ?? Self.fade
            if plays, let heldFrom, heldFrom != held, since < Self.fade {
                return Position(
                    slide: held, progress: 1, previous: heldFrom, fadeIn: TTMotion.crossCurve.progress(at: since),
                    direction: heldDirection, isResting: true
                )
            }
            return Position(slide: held, progress: 1, previous: nil, fadeIn: 1, direction: 0, isResting: true)
        }
        guard plays else { return Position(slide: resting, progress: 1, previous: nil, fadeIn: 1, direction: 0, isResting: true) }
        let elapsed = now.timeIntervalSince(arrivedAt) - Self.startDelay
        guard elapsed > 0 else { return Position(slide: 0, progress: 0, previous: nil, fadeIn: 1, direction: 0, isResting: false) }
        let round = Self.slideLength * Double(count)
        if elapsed >= round {
            let after = elapsed - round
            let last = count - 1
            if resting != last, after < Self.fade {
                return Position(
                    slide: resting, progress: 1, previous: last, fadeIn: TTMotion.crossCurve.progress(at: after), direction: 0,
                    isResting: true
                )
            }
            return Position(slide: resting, progress: 1, previous: nil, fadeIn: 1, direction: 0, isResting: true)
        }
        let whole = Int(elapsed / Self.slideLength)
        let into = elapsed - Double(whole) * Self.slideLength
        let progress = min(1, into / (Self.slideLength - Self.fade))
        if whole > 0, into < Self.fade {
            return Position(
                slide: whole, progress: progress, previous: whole - 1, fadeIn: TTMotion.crossCurve.progress(at: into),
                direction: 0, isResting: false
            )
        }
        return Position(slide: whole, progress: progress, previous: nil, fadeIn: 1, direction: 0, isResting: false)
    }

    /// The tab showed: a new round from the start (`plays` false under Reduce Motion and in snapshots: it rests at once).
    mutating func arrive(at now: Date, plays: Bool) {
        self.plays = plays
        arrivedAt = now
        held = nil
        heldAt = nil
        heldFrom = nil
    }

    /// A swipe: the next slide (`by` 1) or the one before (-1) slides in and the round stops for this visit. Returns false
    /// when there is no slide that way.
    @discardableResult
    mutating func swipe(by step: Int, at now: Date, resting: Int) -> Bool {
        let current = position(at: now, resting: resting).slide
        let target = current + step
        guard (0 ..< count).contains(target) else { return false }
        held = target
        heldAt = now
        heldFrom = current
        heldDirection = step > 0 ? 1 : -1
        return true
    }

    /// Back from a feature's page: the film rests on that feature, with no slide-in.
    mutating func hold(_ slide: Int) {
        held = min(max(slide, 0), count - 1)
        heldAt = nil
        heldFrom = nil
        heldDirection = 0
    }
}
