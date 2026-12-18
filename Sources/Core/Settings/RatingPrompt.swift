import Foundation

/// Why iOS's rating prompt was asked for (`rating_prompt_requested`, TT-287, D153).
enum RatingMoment: String, Sendable {
    /// The next arrival on Schedule after a real ride that ended at your stop less than 5 min late.
    case ride
    /// Schedule with a switched-on My train today that left on time or is still on time.
    case myTrain = "my_train"
    /// Settings › Testing › Rating prompt.
    case testing
}

/// What the rating rule reads from Schedule at rest (`ScheduleViewModel.ratingScreen`).
struct RatingScreen: Equatable, Sendable {
    /// Schedule shows today.
    var isToday: Bool
    /// The shown day's data; nil before the first load.
    var freshness: Freshness?
    /// Today's switched-on My trains on Schedule's route, by status; none on another day.
    var myTrains: [TrainStatus]
}

/// When Train Times asks iOS for its rating prompt (TT-287, D153), pure: iOS's own prompt, nothing of ours before it, at a
/// good moment only. A good moment is the next arrival on Schedule after a real ride that ended at your stop less than
/// 5 min late, or Schedule with a switched-on My train today that left or is still on time. Both need 3 different days of
/// use and Schedule at rest for 2 s (the caller waits). Never while a My train on Schedule is late or cancelled, offline,
/// on a day with a wrong train warning or a ride ended as Not on it or undone by itself, or within 14 days of sending
/// feedback; once per app version and at most once in 120 days (iOS adds its own 3 a year).
enum RatingRule {
    /// Different days of use before any ask.
    static let daysNeeded = 3
    /// Schedule is still this long before the ask.
    static let rest: TimeInterval = 2
    /// A ride that reached your stop this late or later is no good moment.
    static let rideLateLimit: TimeInterval = 5 * 60
    /// A good ride's moment waits this long for the rider's next arrival.
    static let rideMomentLasts: TimeInterval = 24 * 60 * 60
    /// No ask this soon after the rider sent feedback.
    static let quietAfterFeedback: TimeInterval = 14 * 24 * 60 * 60
    /// At most one ask in this long, by our own count.
    static let spacing: TimeInterval = 120 * 24 * 60 * 60

    /// What the store remembers.
    struct History: Equatable, Sendable {
        var daysUsed = 0
        /// This build's version ("1.0.1").
        var version: String
        var askedVersion: String?
        var askedAt: Date?
        var feedbackAt: Date?
        /// A wrong train warning, or a ride ended as Not on it or undone by itself, on that day.
        var badDay: ServiceDay?
        /// When a good ride ended; nil once asked or with none.
        var rideAt: Date?
        /// When the app last came to the front from away (a cold start or back from the background).
        var openedAt: Date?
    }

    /// Whether anything could ask now, before Schedule is read: the days, the version, the 120 days, the bad day and the
    /// quiet after feedback.
    static func mayAsk(_ history: History, now: Date) -> Bool {
        guard history.daysUsed >= daysNeeded, history.askedVersion != history.version else { return false }
        if let askedAt = history.askedAt, now.timeIntervalSince(askedAt) < spacing { return false }
        if let feedbackAt = history.feedbackAt, now.timeIntervalSince(feedbackAt) < quietAfterFeedback { return false }
        return history.badDay != ServiceDay(containing: now)
    }

    /// The good moment Schedule at rest is, or nil.
    static func moment(_ history: History, screen: RatingScreen, now: Date) -> RatingMoment? {
        guard mayAsk(history, now: now), let freshness = screen.freshness else { return nil }
        if case .offline = freshness { return nil }
        guard !screen.myTrains.contains(where: isLateOrCancelled) else { return nil }
        if let rideAt = history.rideAt, let openedAt = history.openedAt, openedAt > rideAt,
           now.timeIntervalSince(rideAt) < rideMomentLasts {
            return .ride
        }
        if screen.isToday, freshness.isLive, screen.myTrains.contains(where: isOnTime) { return .myTrain }
        return nil
    }

    /// A ride that ended at your stop (by itself after it, or End ride or Done there) less than 5 min late.
    static func isGoodRide(_ reason: RideEndReason, arrivedAt: Date?, scheduledArrival: Date?) -> Bool {
        guard reason == .arrived || reason == .byRider, let arrivedAt, let scheduledArrival else { return false }
        return arrivedAt.timeIntervalSince(scheduledArrival) < rideLateLimit
    }

    /// A ride ending that makes the day a bad one.
    static func spoilsDay(_ reason: RideEndReason) -> Bool {
        reason == .notOnIt || reason == .autoUndone || reason == .wrongTrain
    }

    /// "On time" on the card: fresh live data says so, or says nothing about the train.
    private static func isOnTime(_ status: TrainStatus) -> Bool {
        switch status {
        case .onTime, .scheduled: true
        default: false
        }
    }

    private static func isLateOrCancelled(_ status: TrainStatus) -> Bool {
        switch status {
        case .delayed, .cancelled, .stopSkipped: true
        default: false
        }
    }
}

/// The rating prompt's store and its one door (TT-287, D153), one per app (`AppDelegate.rating`): it counts the days of
/// use and the rides that reached your stop, keeps a good ride's moment, a bad day, when feedback was sent and the last ask,
/// on device; `ask(_:)` is called by Schedule after 2 s at rest and says whether to show iOS's prompt. In fixture runs,
/// previews and the unit test host it never asks by itself and keeps nothing on device.
@MainActor
final class RatingPrompt {
    enum Key {
        static let days = "rating.days"
        static let lastDay = "rating.lastDay"
        static let rides = "rating.rides"
        static let rideAt = "rating.rideAt"
        static let badDay = "rating.badDay"
        static let feedbackAt = "rating.feedbackAt"
        static let askedVersion = "rating.askedVersion"
        static let askedAt = "rating.askedAt"
        static let forced = "rating.forced"
    }

    private let defaults: UserDefaults?
    /// Stands in for `defaults` when there are none.
    private var memory: [String: Any] = [:]
    private let clock: any AppClock
    private let version: String
    private let asksByItself: Bool
    private var openedAt: Date?
    private var isAway = true
    private var following: Task<Void, Never>?

    init(defaults: UserDefaults?, clock: any AppClock = SystemClock(), version: String, asksByItself: Bool) {
        self.defaults = defaults
        self.clock = clock
        self.version = version
        self.asksByItself = asksByItself
    }

    /// Different days the app came to the front.
    var daysUsed: Int { value(Key.days) as? Int ?? 0 }
    /// Real rides that reached your stop.
    var rides: Int { value(Key.rides) as? Int ?? 0 }
    /// Settings › Testing asked for the prompt on the next still Schedule.
    var isForced: Bool { value(Key.forced) as? Bool ?? false }

    var history: RatingRule.History {
        RatingRule.History(
            daysUsed: daysUsed,
            version: version,
            askedVersion: value(Key.askedVersion) as? String,
            askedAt: value(Key.askedAt) as? Date,
            feedbackAt: value(Key.feedbackAt) as? Date,
            badDay: (value(Key.badDay) as? String).flatMap { ServiceDay($0) },
            rideAt: value(Key.rideAt) as? Date,
            openedAt: openedAt
        )
    }

    /// Worth waiting on Schedule's rest at all: forced, or the rule could ask once Schedule is read.
    var mayAsk: Bool {
        isForced || (asksByItself && RatingRule.mayAsk(history, now: clock.now))
    }

    // MARK: What happens

    /// The app is in front: a new day counts once, and after a cold start or the background this is an arrival.
    func opened() {
        let now = clock.now
        let today = ServiceDay(containing: now).description
        if value(Key.lastDay) as? String != today {
            set(daysUsed + 1, Key.days)
            set(today, Key.lastDay)
        }
        if isAway {
            isAway = false
            openedAt = now
        }
    }

    func wentToBackground() {
        isAway = true
    }

    /// Follows the app's ride engine (never a demo's): a ride that reached your stop counts, a good one leaves its moment for
    /// the next arrival, and Not on it, the undo by itself and the wrong train's ending spoil the day.
    func follow(_ engine: RideEngine) {
        following?.cancel()
        let events = engine.events()
        following = Task { [weak self, weak engine] in
            for await event in events {
                guard let self, let engine else { return }
                guard case .update(let state) = event, state.phase == .ended, let reason = state.endReason else { continue }
                self.rideEnded(reason, arrivedAt: engine.arrivedAt, scheduledArrival: engine.plan?.stops.last?.arrival)
            }
        }
    }

    func rideEnded(_ reason: RideEndReason, arrivedAt: Date?, scheduledArrival: Date?) {
        if RatingRule.spoilsDay(reason) {
            markBadDay()
            return
        }
        guard arrivedAt != nil else { return }
        set(rides + 1, Key.rides)
        if RatingRule.isGoodRide(reason, arrivedAt: arrivedAt, scheduledArrival: scheduledArrival) {
            set(clock.now, Key.rideAt)
        }
    }

    /// A wrong train warning showed, or a ride ended as Not on it or undone: no ask today.
    func markBadDay() {
        set(ServiceDay(containing: clock.now).description, Key.badDay)
    }

    /// The rider sent feedback: no ask for 14 days.
    func feedbackSent() {
        set(clock.now, Key.feedbackAt)
    }

    /// Settings › Testing › Rating prompt: asks on the next still Schedule whatever the rule says, and is not counted.
    func askOnNextStill() {
        set(true, Key.forced)
    }

    /// Schedule has been at rest for 2 s showing `screen`: the moment to show iOS's prompt for, recorded and sent to
    /// analytics, or nil.
    @discardableResult
    func ask(_ screen: RatingScreen) -> RatingMoment? {
        let now = clock.now
        let moment: RatingMoment
        if isForced {
            moment = .testing
            remove(Key.forced)
        } else {
            guard asksByItself, let found = RatingRule.moment(history, screen: screen, now: now) else { return nil }
            moment = found
            set(version, Key.askedVersion)
            set(now, Key.askedAt)
            remove(Key.rideAt)
        }
        Analytics.track(.ratingPromptRequested(moment: moment, daysUsed: daysUsed, rides: rides))
        return moment
    }

    // MARK: Storage

    private func value(_ key: String) -> Any? {
        if let defaults { return defaults.object(forKey: key) }
        return memory[key]
    }

    private func set(_ value: Any, _ key: String) {
        if let defaults { defaults.set(value, forKey: key) } else { memory[key] = value }
    }

    private func remove(_ key: String) {
        if let defaults { defaults.removeObject(forKey: key) } else { memory[key] = nil }
    }
}
