import SwiftUI

/// The first train strip (TT-288, D157; Schedule canvas, boards 29 to 36): a new rider sees their trains first, then one
/// strip in Schedule's strip slot, "Got a usual train?", leads to the first saved train, which is what puts the countdown and
/// the platform on the Lock Screen. It shows once Schedule's cards have arrived on Today (`scheduleReady`, from
/// `ScheduleView`), on at most 5 different days, until the first train is saved or "Not now"; never for an install that
/// already has a train in My trains. "Show me" opens the Lock Screen card's three steps in the sheet form (`intro`) and does
/// not answer the strip; the sheet's "Pick my train" bumps `pickRequest`, and Schedule goes back to Now and points at the
/// next train's bell. One per app, made by `RootView`.
@Observable @MainActor
final class FirstTrainStrip {
    /// What is kept on device (`firstTrain`).
    struct Kept: Codable, Equatable {
        /// Saved a first train, or "Not now": the strip never shows again.
        var isAnswered = false
        /// The calendar days the strip was on screen ("2026-12-20"), at most `FirstTrainStrip.days`.
        var days: [String] = []
        /// `first_train_strip_shown` went (once per install).
        var reportedShown = false
        /// `first_train_strip_answered` `show_me` went (the first tap only).
        var reportedShowMe = false
    }

    static let storageKey = "firstTrain"
    /// On at most this many different days.
    static let days = 5
    /// After "Pick my train" the next train's bell pops this long after the sheet starts to go.
    static let hintDelay: Duration = .milliseconds(400)

    private(set) var kept: Kept
    /// "Show me"'s sheet, a visit of the Lock Screen card's intro; nil while closed.
    private(set) var intro: FirstTrainIntro?
    /// Bumped by "Pick my train": Schedule goes back to Now and the next train's bell pops.
    private(set) var pickRequest = 0
    /// Schedule shows its cards on Today, its arrival over: set by `ScheduleView`.
    var scheduleReady = false
    /// Settings › Testing › First train strip: shown on the next ready Schedule whatever the rule says, until "Not now" or a
    /// change to My trains; nothing of it is kept or counted.
    private(set) var forced = false

    private let shows: Bool
    private let defaults: UserDefaults?
    private let clock: any AppClock
    private let hasTrain: @MainActor () -> Bool
    private let haptics: any HapticPlaying
    private var introCount = 0

    /// `shows` false never shows it (previews, the unit test host, fixture runs but its own UI test). `defaults` nil keeps
    /// it in memory. `hasTrain`: My trains holds a train, saved or on its way to the server.
    init(
        shows: Bool = true, defaults: UserDefaults?, clock: any AppClock = SystemClock(),
        hasTrain: @escaping @MainActor () -> Bool, haptics: any HapticPlaying = TTHaptics.shared
    ) {
        self.shows = shows
        self.defaults = defaults
        self.clock = clock
        self.hasTrain = hasTrain
        self.haptics = haptics
        kept = defaults?.data(forKey: Self.storageKey).flatMap { try? JSONDecoder().decode(Kept.self, from: $0) } ?? Kept()
    }

    /// In the slot after the wrong train warning, the ride, the departure question and the other one-time strips
    /// (`RideStripContent`): Schedule ready on Today, not answered, no train in My trains, on one of its 5 days.
    var isShown: Bool {
        guard shows, scheduleReady else { return false }
        if forced { return true }
        guard !kept.isAnswered, !hasTrain() else { return false }
        return kept.days.count < Self.days || kept.days.contains(today)
    }

    private var today: String { ServiceDay(calendarDayContaining: clock.now).description }

    // MARK: The strip

    /// The strip is on screen: today counts as one of its days, and `first_train_strip_shown` goes once per install. Only
    /// while the app is on screen (D154), so a strip nobody saw counts when seen.
    func stripAppeared() {
        guard isShown, !forced, Analytics.isOnScreen else { return }
        if !kept.days.contains(today) { kept.days.append(today) }
        if !kept.reportedShown {
            kept.reportedShown = true
            Analytics.track(.firstTrainStripShown)
        }
        save()
    }

    /// "Show me": the sheet. The strip stays until a save, "Not now" or its 5 days, so the rider can open the sheet again.
    func showMe() {
        if !forced, !kept.reportedShowMe {
            kept.reportedShowMe = true
            save()
            Analytics.track(.firstTrainStripAnswered("show_me"))
        }
        introCount += 1
        let clock = clock
        intro = FirstTrainIntro(
            id: introCount,
            session: FeatureIntroSession(
                feature: .lockCard, source: .firstTrain, loops: false, outcome: .dismissed, now: { clock.now }
            )
        )
    }

    /// "Not now": the strip goes for good.
    func notNow() {
        guard !forced else {
            forced = false
            return
        }
        guard !kept.isAnswered else { return }
        kept.isAnswered = true
        save()
        Analytics.track(.firstTrainStripAnswered("not_now"))
    }

    /// A train in My trains was kept by the server (`RootView`, at launch and on each change): the strip goes for good,
    /// answered `saved` if it had shown. An install that already had one when this came is answered with nothing sent.
    func trainKept() {
        guard !kept.isAnswered else { return }
        kept.isAnswered = true
        save()
        if !kept.days.isEmpty { Analytics.track(.firstTrainStripAnswered("saved")) }
    }

    /// My trains changed: a forced strip goes.
    func alertsChanged() {
        forced = false
    }

    // MARK: The sheet

    /// A step moved by a tap: Tick, as on the first turn's sheet.
    func introStepped() {
        haptics.play(.introStep)
    }

    /// "Pick my train" (its own Tap): the sheet closes, `feature_intro_closed` says `pick_my_train`, and Schedule goes
    /// back to Now and points at the next train's bell.
    func pickMyTrain() {
        guard let intro else { return }
        intro.session.pickedMyTrain()
        intro.session.close()
        self.intro = nil
        pickRequest += 1
    }

    /// The sheet went another way (a swipe down, a tap outside it): Schedule stays as it was.
    func closeIntro() {
        intro?.session.close()
        intro = nil
    }

    // MARK: Testing

    /// Settings › Testing › First train strip.
    func showForTesting() {
        forced = true
    }

    private func save() {
        guard let defaults, let data = try? JSONEncoder().encode(kept) else { return }
        defaults.set(data, forKey: Self.storageKey)
    }
}

/// One opening of the first train strip's sheet: its intro visit (`feature_intro_opened` and `_closed` with source
/// `first_train`).
struct FirstTrainIntro: Identifiable {
    let id: Int
    let session: FeatureIntroSession
}

extension EnvironmentValues {
    /// The first train strip (TT-288, D157), from `RootView`; nil in previews and snapshots of Schedule alone.
    @Entry var firstTrainStrip: FirstTrainStrip? = nil
}
