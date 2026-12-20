import Foundation
import Observation
import UIKit

/// The one-tap bell on each card and its glass capsule (TT-141, TT-191). A tap turns the card's alert on: the bell pops and
/// waits at half strength while the server stores it, then goes solid and the capsule says "In My trains · 7:32 AM" with Repeat.
/// A second tap turns it off ("Removed · 7:32 AM" with Undo).
///
/// Permission from the bell (TT-190, D72): the first tap ever is the request, with no sheet of ours first. The bell holds
/// while iOS asks; Allow turns the alert on, Don't Allow saves nothing: the bell shakes and the capsule says "Notifications
/// are off · Turn on". With notifications off a later tap saves nothing either: the bell shakes and the notifications-off
/// sheet rises, one clear step to Turn on in iOS Settings (TT-294, D157). Either way, back with notifications on, the bell
/// that was tapped turns on.
///
/// One alert per card (TT-189, D70): the bell shows and changes the alert that covers its train on that day
/// (`AlertRules.alert(for:on:)`), so a repeating alert fills the bell on each of its days, and a tap never adds a second one.
///
/// Nothing is half-kept (TT-191, D71): every change is saved through `AlertRules.commit(_:)`, so a new alert the server
/// cannot take leaves an outline bell and no alert, and a change it cannot take goes back to what was saved. The capsule is
/// the only place a failure shows ("Couldn't turn alert on · Try again"). Repeat makes the same alert repeat and grows the
/// capsule into the day panel, where every tile saves by itself.
@Observable @MainActor
final class AlertBellModel {
    /// The bell's faces (`BellFace`, TT-190): outline, the hold while iOS asks, waiting at half strength while the alert is
    /// saved (taps do nothing), filled, and crossed while notifications are off (a tap explains, never deletes).
    typealias Bell = BellFace

    /// The glass capsule above the tab bar (TT-191, D71). One at a time: a new one takes the last one's place, its words
    /// cross-fading in, and restarts the time, 5 s with an action and 2.5 s without. Repeat grows it into the day panel,
    /// which stays until it is closed.
    struct Capsule: Equatable, Identifiable {
        enum Kind: Equatable {
            /// "In My trains · 7:32 AM" with Repeat; a repeating alert reads "In My trains · 7:32 AM, Mon to Fri", with no action.
            case on
            /// "Removed · 7:32 AM" with Undo; a repeating alert, switched off on every day, reads "…, all days".
            case off
            /// "Couldn't turn alert on", "Couldn't change days" or "Couldn't turn alert off", with Try again.
            case failed(Failure)
            /// "Notifications are off" with Turn on, which opens the app's page in iOS Settings: a bell tapped after Don't
            /// Allow, or with notifications off (TT-190).
            case notificationsOff
            /// "Notifications are on", with the tick, once they are back on (TT-190 shows it).
            case notificationsOn
            /// "Tap the bell of your new train" with Cancel, after a Time changed row's "Pick a new train" (TT-193): the
            /// bell tapped next takes over the old alert's days and the old alert goes. It stays until then.
            case newTrain
            /// "Alert removed" with Undo, on Schedule after Trip details' Remove alert (TT-254); the Alerts tab has its own.
            case removed
        }

        enum Failure: Equatable {
            case turnOn
            case changeDays
            case turnOff
        }

        /// The action's feel (TT-279, D147): Undo and Try again play the bell's own feels when they land; Repeat, Turn on
        /// and Cancel tap.
        var actionFeel: HapticMoment? {
            switch kind {
            case .off, .removed, .failed: nil
            case .on, .notificationsOff, .notificationsOn, .newTrain: .press
            }
        }

        /// A new capsule has a new id.
        let id: Int
        let kind: Kind
        /// The train it speaks of, named by its scheduled departure (D9); nil for one about notifications.
        let trip: Trip?
        let route: Route?
        /// A repeating alert's days, which the words name; empty for a one-day alert.
        var repeats: [Int] = []
        /// The day panel: open while set, with the days lit. No day lit means that day only.
        var panelDays: [Int]?

        var isPanelOpen: Bool { panelDays != nil }

        /// Repeat (a one-day alert just turned on), Undo, Try again or Turn on.
        var hasAction: Bool {
            switch kind {
            case .on: repeats.isEmpty
            case .off, .failed, .notificationsOff, .newTrain, .removed: true
            case .notificationsOn: false
            }
        }
    }

    /// The notifications-off sheet (TT-294, D157): "Notifications are off", Turn on in iOS Settings and Not now, after a
    /// tap refused while notifications are off that was not the rider's own Don't Allow a moment ago. It names the train
    /// that turns on when the rider is back with notifications on.
    struct NotificationsSheet: Identifiable, Equatable {
        /// A new sheet has a new id.
        let id: Int
        let trip: Trip
        let route: Route
        /// iOS kept no answer to its dialog: still not asked after the ask (seen on iOS 27).
        let unanswered: Bool
    }

    /// The app's page in the Settings app, where notifications are turned back on (the capsule's Turn on and the sheet's).
    static let notificationSettingsURL = URL(string: UIApplication.openNotificationSettingsURLString)!

    let rules: AlertRules
    private(set) var capsule: Capsule?
    /// The notifications-off sheet while it is up (TT-294, D157); the view that shows this model's bells presents it.
    private(set) var notificationsSheet: NotificationsSheet?
    /// Counts alerts turned on.
    private(set) var enabledCount = 0
    /// Counts refusals (notifications off, or a save that failed) (TT-190).
    private(set) var refusedCount = 0
    /// The train whose bell asked iOS, while the dialog is up (TT-190).
    private(set) var asking: TripKey?
    /// The train whose alert is being saved after its tap: its bell waits, also before the save is in flight.
    private var saving: TripKey?
    /// Each train's refusals: its bell shakes on each one (TT-190).
    private var shakeCounts: [TripKey: Int] = [:]
    /// The bell whose capsule's Turn on went to iOS Settings: it turns on when the app is back with notifications on.
    @ObservationIgnored private var turnsOnWhenBack: (trip: Trip, route: Route)?
    /// Between the bell's shake and the capsule that explains it (the Motion board's Refused: 120 ms).
    private let refusalDelay: Duration
    /// After iOS's answer: until the app is active again and 0.15 s more, so the pop or the shake is seen (TT-190).
    private let afterPrompt: @MainActor () async -> Void
    private let actionDuration: Duration
    private let plainDuration: Duration
    /// The feels (TT-214, D93): Rail joint when an alert turns on, Tap when it turns off, Warning on a refusal, Fail when a
    /// save fails.
    private let haptics: any HapticPlaying
    /// A save not back this long after the tap plays the soft wait tap at once, and Rail joint when On lands.
    private let slowSaveAfter: Duration
    /// Trains whose tap is being handled, so repeated taps send one request.
    @ObservationIgnored private var busy: Set<TripKey> = []
    @ObservationIgnored private var capsuleCount = 0
    @ObservationIgnored private var sheetCount = 0
    @ObservationIgnored private var hideTask: Task<Void, Never>?
    /// What the capsule up offers: the alert Undo puts back, or the change Try again repeats.
    @ObservationIgnored private var undoRule: AlertRule?
    @ObservationIgnored private var retry: Retry?
    /// The alert the open day panel changes.
    @ObservationIgnored private var panelRuleID: AlertRule.ID?
    /// The latest days asked for in the panel or on Trip details' alert card, saved one change at a time by `daySaving`.
    /// Observed: the card's marks show them at once (TT-254).
    private var wanted: WantedDays?
    /// Trip details' alert switch while its save is on its way: the switch shows the new value at once (TT-254).
    private var switching: (ruleID: AlertRule.ID, isOn: Bool)?
    /// The switch's save on its way: a day mark tapped meanwhile saves once it is back, so neither change is lost (an alert's
    /// second save in flight would send nothing, TT-254).
    @ObservationIgnored private var switchSaving: Task<Bool, Never>?
    @ObservationIgnored private var daySaving: Task<Void, Never>?
    /// A one-day alert's delete on its way to the server: Undo waits for it, so its save lands after it.
    @ObservationIgnored private var offTask: Task<Void, Never>?
    /// The alert whose usual train changed, while "Tap the bell of your new train" is up (TT-193).
    @ObservationIgnored private(set) var replacing: AlertRule?

    private enum Retry {
        case turnOn(Trip, Route)
        case changeDays([Int], ruleID: AlertRule.ID, Trip, Route)
        case turnOff(Trip, Route)
        /// Trip details' alert switch (TT-254).
        case setSwitch(Bool, ruleID: AlertRule.ID, Trip, Route)
        /// Undo on "Alert removed" (TT-254).
        case restore(AlertRule)
    }

    private struct WantedDays: Equatable {
        let ruleID: AlertRule.ID
        let days: [Int]
        let trip: Trip
        let route: Route
    }

    /// A capsule with an action shows for 5 s, one without for 2.5 s (TT-191). Tests pass no
    /// `refusalDelay` and an `afterPrompt` that returns at once (TT-190), and a fake `haptics` (TT-214).
    init(
        rules: AlertRules, actionDuration: Duration = .seconds(5), plainDuration: Duration = .milliseconds(2500),
        refusalDelay: Duration = .milliseconds(120),
        afterPrompt: @escaping @MainActor () async -> Void = AlertBellModel.waitUntilActive,
        haptics: any HapticPlaying = TTHaptics.shared, slowSaveAfter: Duration = .milliseconds(150)
    ) {
        self.rules = rules
        self.actionDuration = actionDuration
        self.plainDuration = plainDuration
        self.refusalDelay = refusalDelay
        self.afterPrompt = afterPrompt
        self.haptics = haptics
        self.slowSaveAfter = slowSaveAfter
    }

    /// The card's face (TT-189, TT-190). A rule paused on the Alerts tab (TT-143) or by the bell sends nothing, so its bell
    /// is outlined; one that is switched on but cannot reach the rider is crossed.
    func bell(for trip: Trip, on route: Route) -> Bell {
        if asking == trip.key { return .asking }
        if saving == trip.key { return .waiting }
        guard let rule = rules.alert(for: trip, on: route), !rule.paused else { return .off }
        return switch rules.state(of: rule) {
        case .on: .on
        // A day change from the panel keeps the bell on while it saves: the alert was on before and stays on (or goes
        // back to what was saved, still on).
        case .settingUp: wanted?.ruleID == rule.id ? .on : .waiting
        case .notificationsOff: .crossed
        case .couldNotSave, .reviewNeeded: .off
        }
    }

    /// How many times this train's bell has shaken: it shakes again each time the number grows.
    func shakes(for trip: Trip) -> Int {
        shakeCounts[trip.key] ?? 0
    }

    /// Turns the card's alert off or on (TT-189): an alert that is on goes off (a one-day alert is deleted, a repeating one
    /// is switched off and keeps its days); one that is off, paused or not saved is switched on again. With no alert on
    /// the card, a repeating alert for the same usual train takes this day too, else a new This-trip alert is made. A bell
    /// tapped while the day panel is open closes it first. Turning on asks for permission first (`mayAlert`, TT-190).
    func tap(_ trip: Trip, on route: Route) async {
        guard !busy.contains(trip.key) else { return }
        busy.insert(trip.key)
        defer { busy.remove(trip.key) }
        closePanel()
        if let old = replacing {
            await replace(old, with: trip, on: route)
            return
        }
        // A day change from the panel still saving for this alert (its bell shows on meanwhile): the tap acts once it has
        // settled, on what was saved.
        if let saving = daySaving, let id = rules.alert(for: trip, on: route)?.id, wanted?.ruleID == id { await saving.value }

        let existing = rules.alert(for: trip, on: route)
        if let existing {
            switch rules.state(of: existing) {
            case .settingUp:
                return
            case .on where !existing.paused:
                await turnOff(existing, trip: trip, route: route)
                return
            case .on, .notificationsOff, .couldNotSave, .reviewNeeded:
                break
            }
        }
        guard await mayAlert(trip, on: route) else { return }
        // Again after the wait for permission: the alert may have changed meanwhile.
        var rule = rules.alert(for: trip, on: route) ?? newAlert(for: trip, on: route)
        rule.paused = false
        await turnOn(rule, trip: trip, route: route)
    }

    /// The permission rule (TT-190, D72), in this model so Trip details reuses it (TT-192): true while notifications are
    /// allowed. Not asked yet, iOS asks now, the train's bell holding until the app is active again. Refused, nothing is
    /// saved and the bell shakes with the warning haptic: right after the rider's own Don't Allow the capsule follows, as
    /// they have just chosen; otherwise (notifications off from before, or iOS kept no answer to its dialog) the
    /// notifications-off sheet rises (TT-294, D157). A caller that gets true saves at once, in the same turn of the main
    /// actor, so the hold runs straight into the bell's wait.
    func mayAlert(_ trip: Trip, on route: Route) async -> Bool {
        await rules.refreshPermission()
        var asked = false
        if rules.permission == .notAsked {
            asking = trip.key
            await rules.requestPermission()
            await afterPrompt()
            asking = nil
            asked = true
        }
        if rules.permission == .allowed { return true }
        if asked, rules.permission == .off {
            await refuse(.notificationsOff, trip: trip, route: route)
        } else {
            await showNotificationsSheet(for: trip, on: route, unanswered: rules.permission == .notAsked)
        }
        return false
    }

    /// The notifications-off sheet closed (TT-294, D157): Turn on in iOS Settings remembers the train, so it turns on when the
    /// rider is back with notifications on (`cameBack()`; the view opens `notificationSettingsURL`); Not now and a swipe
    /// down forget it. Once per sheet: a second call does nothing.
    func closeNotificationsSheet(_ answer: NotificationsSheetAnswer, source: NotificationsSheetSource) {
        guard let sheet = notificationsSheet else { return }
        notificationsSheet = nil
        if answer == .settings { turnsOnWhenBack = (sheet.trip, sheet.route) }
        Analytics.track(.notificationsSheetAnswered(answer, source: source, unanswered: sheet.unanswered))
    }

    /// Trip details' Repeat (TT-192, D77): the day panel for the train's alert, with no capsule before it. A one-day alert
    /// starts repeating as the capsule's Repeat makes it (Mon to Fri, on a weekend train that day alone); a repeating one
    /// opens on its days. Tapped again while it is open, the panel closes.
    func togglePanel(for trip: Trip, on route: Route) {
        if capsule?.isPanelOpen == true { return closePanel() }
        guard let rule = rules.alert(for: trip, on: route), !rule.paused else { return }
        hideTask?.cancel()
        let repeats = rule.kind == .repeating ? rule.weekdays : []
        let days = repeats.isEmpty ? AlertDays.repeatDays(for: trip.key.serviceDay) : repeats
        capsuleCount += 1
        capsule = Capsule(id: capsuleCount, kind: .on, trip: trip, route: route, repeats: repeats, panelDays: days)
        undoRule = nil
        retry = nil
        panelRuleID = rule.id
        if repeats.isEmpty { want(days, ruleID: rule.id, trip: trip, route: route) }
    }

    /// Another model on the same alert rules and timings, with a capsule of its own: Trip details' (TT-192), so its
    /// capsule and panel never show on Schedule under the sheet.
    func sibling() -> AlertBellModel {
        AlertBellModel(
            rules: rules, actionDuration: actionDuration, plainDuration: plainDuration,
            refusalDelay: refusalDelay, afterPrompt: afterPrompt, haptics: haptics, slowSaveAfter: slowSaveAfter
        )
    }

    /// The capsule's Turn on: the capsule goes and the bell is remembered, so it turns on when the rider comes back from
    /// iOS Settings with notifications on (`cameBack()`). The view opens `notificationSettingsURL`.
    func turnOnInSettings() {
        guard let capsule, capsule.kind == .notificationsOff else { return }
        if let trip = capsule.trip, let route = capsule.route { turnsOnWhenBack = (trip, route) }
        dismissCapsule()
    }

    /// The app is active again: the bell whose Turn on went to iOS Settings turns on if notifications are now on, and is
    /// forgotten either way. RootView calls it on every return to the foreground.
    func cameBack() async {
        guard let back = turnsOnWhenBack else { return }
        turnsOnWhenBack = nil
        await rules.refreshPermission()
        guard rules.permission == .allowed, bell(for: back.trip, on: back.route) == .off else { return }
        await tap(back.trip, on: back.route)
    }

    /// Waits until the app is active again after the iOS dialog, then 0.15 s, so the bell finishes where the rider sees it
    /// (the Motion board's First tap ever).
    static func waitUntilActive() async {
        while UIApplication.shared.applicationState != .active {
            try? await Task.sleep(for: .milliseconds(50))
        }
        try? await Task.sleep(for: .milliseconds(150))
    }

    // MARK: The capsule's actions

    /// Repeat on "Alert on" (TT-191): the same alert now repeats Mon to Fri (on a weekend train, that day alone) and the
    /// capsule grows into the day panel, which has no time limit.
    func repeatTapped() {
        guard var capsule, capsule.kind == .on, capsule.repeats.isEmpty, !capsule.isPanelOpen,
              let trip = capsule.trip, let route = capsule.route,
              let rule = rules.alert(for: trip, on: route), rule.kind == .thisTrip else { return }
        hideTask?.cancel()
        let days = AlertDays.repeatDays(for: trip.key.serviceDay)
        capsule.panelDays = days
        self.capsule = capsule
        panelRuleID = rule.id
        want(days, ruleID: rule.id, trip: trip, route: route)
    }

    /// A day tile: lit or not at once with Tick, on or off (TT-279, D147: every tap answers), then saved by itself. No day
    /// lit makes it an alert for the panel's train alone.
    func toggleDay(_ day: Int) {
        guard var capsule, var days = capsule.panelDays, let trip = capsule.trip, let route = capsule.route,
              let ruleID = panelRuleID else { return }
        haptics.play(.day)
        if let index = days.firstIndex(of: day) {
            days.remove(at: index)
        } else {
            days = (days + [day]).sorted()
        }
        capsule.panelDays = days
        self.capsule = capsule
        want(days, ruleID: ruleID, trip: trip, route: route)
    }

    /// The tick, a tap outside or a scroll: the panel leaves. Days still saving carry on.
    func closePanel() {
        guard capsule?.isPanelOpen == true else { return }
        dismissCapsule()
    }

    /// Undo on "Alert off": the alert back as it was, with the same id and days (TT-191). Undo on "Alert removed": the
    /// alert back as it was, switched on or off, with Tap (TT-254).
    func undo() async {
        if capsule?.kind == .removed { return await undoRemove() }
        guard let capsule, capsule.kind == .off, let rule = undoRule, let trip = capsule.trip, let route = capsule.route,
              !busy.contains(trip.key) else { return }
        undoRule = nil
        busy.insert(trip.key)
        defer { busy.remove(trip.key) }
        if let offTask { await offTask.value }
        var back = rule
        back.paused = false
        await turnOn(back, trip: trip, route: route)
    }

    /// Try again on "Couldn't …": the same change once more.
    func tryAgain() async {
        guard let retry else { return }
        self.retry = nil
        switch retry {
        case let .turnOn(trip, route):
            guard !isWorking(trip, on: route) else { return dismissCapsule() }
            await tap(trip, on: route)
        case let .turnOff(trip, route):
            guard isWorking(trip, on: route) else { return dismissCapsule() }
            await tap(trip, on: route)
        case let .setSwitch(isOn, ruleID, trip, route):
            dismissCapsule()
            await setSwitch(isOn, for: ruleID, trip: trip, route: route)
        case let .restore(rule):
            dismissCapsule()
            await restore(rule)
        case let .changeDays(days, ruleID, trip, route):
            hideTask?.cancel()
            let shown = capsule?.id
            // Through the one save loop, so it never runs beside a panel's.
            want(days, ruleID: ruleID, trip: trip, route: route)
            if let saving = daySaving { await saving.value }
            // Something newer took the capsule's place meanwhile (a failure that came back says so itself): leave it.
            guard capsule?.id == shown else { return }
            guard let rule = rules.rules.first(where: { $0.id == ruleID }), Self.rule(rule, has: days, for: trip) else {
                // The alert went or changed elsewhere meanwhile: nothing left to try again.
                return dismissCapsule()
            }
            show(.on, trip: trip, route: route, repeats: rule.kind == .repeating ? rule.weekdays : [])
        }
    }

    /// A finger on the capsule holds it; lifted, its time starts again.
    func holdCapsule(_ holding: Bool) {
        guard let capsule, !capsule.isPanelOpen else { return }
        if holding {
            hideTask?.cancel()
        } else {
            scheduleHide(capsule)
        }
    }

    /// "Notifications are off" with Turn on, or "Notifications are on", with no train.
    func showNotifications(on: Bool) {
        show(on ? .notificationsOn : .notificationsOff, trip: nil, route: nil)
    }

    /// "Pick a new train" on a Time changed row (TT-193): "Tap the bell of your new train · Cancel" on Schedule, with no
    /// time limit; the bell tapped next takes over this alert's days.
    func pickNewTrain(replacing rule: AlertRule) {
        show(.newTrain, trip: nil, route: nil)
        replacing = rule
    }

    func dismissCapsule() {
        hideTask?.cancel()
        capsule = nil
        undoRule = nil
        retry = nil
        panelRuleID = nil
        replacing = nil
    }

    // MARK: Trip details' alert card (TT-254, D129)

    /// What the card's switch shows: the value on its way to the server, else the saved one.
    func isSwitchedOn(_ rule: AlertRule) -> Bool {
        if let switching, switching.ruleID == rule.id { return switching.isOn }
        return !rule.paused
    }

    /// The days the card's marks show while a change saves; nil once the alert has them.
    func pendingDays(for ruleID: AlertRule.ID) -> [Int]? {
        guard let wanted, wanted.ruleID == ruleID else { return nil }
        return wanted.days
    }

    /// The card's switch: the alert switched on or off with the same id and days (a one-day alert too: switched off, it
    /// stays, grey), Click as the thumb lands. Turning on asks for permission first (`mayAlert`). With notifications off
    /// the tap only nudges (the My train sheet already shows "Turn on in iOS Settings"): the switch keeps its place,
    /// Warning, "Notifications are off · Turn on". A save that fails goes back, with Fail and "Couldn't … · Try again".
    /// `feel`: a button's feel when the save lands (the My train sheet's Turn on plays Rail joint, TT-274) in place of the
    /// switch's Click.
    func setSwitch(_ isOn: Bool, for ruleID: AlertRule.ID, trip: Trip, route: Route, feel: HapticFeel? = nil) async {
        guard let rule = rules.rules.first(where: { $0.id == ruleID }), isSwitchedOn(rule) != isOn,
              !busy.contains(trip.key) else { return }
        if rules.permission == .off {
            await refuse(.notificationsOff, trip: trip, route: route)
            return
        }
        busy.insert(trip.key)
        defer { busy.remove(trip.key) }
        switching = (ruleID, isOn)
        if feel == nil { SwitchClick.tapped(from: !isOn, to: isOn, haptics: haptics) }
        // A day mark of this alert still saving: the switch saves once it has settled, on what was saved.
        if let saving = daySaving, wanted?.ruleID == ruleID { await saving.value }
        if isOn, !(await mayAlert(trip, on: route)) {
            switching = nil
            return
        }
        guard var current = rules.rules.first(where: { $0.id == ruleID }) else {
            switching = nil
            return
        }
        current.paused = !isOn
        let change = current
        let save = Task { await self.rules.commit(change) }
        switchSaving = save
        let saved = await save.value
        switchSaving = nil
        switching = nil
        guard saved else {
            haptics.play(.fail)
            show(
                .failed(isOn ? .turnOn : .turnOff), trip: trip, route: route,
                retry: .setSwitch(isOn, ruleID: ruleID, trip, route)
            )
            return
        }
        // Notifications turned off in iOS Settings while it saved.
        if isOn, rules.state(of: current) == .notificationsOff {
            await refuse(.notificationsOff, trip: trip, route: route)
            return
        }
        if let feel { haptics.play(feel) }
    }

    /// A day mark: the alert's days with that day lit or cleared (`AlertDays.toggled`, the last lit day stays lit; a one-day
    /// alert starts repeating and keeps its own day), shown at once with Tick and saved by itself, the same id
    /// (`want`), keeping the switch. Works while notifications are off; Trip details takes no tap on the marks while the
    /// alert is switched off.
    func tapDay(_ day: Int, for ruleID: AlertRule.ID, trip: Trip, route: Route) {
        guard let rule = rules.rules.first(where: { $0.id == ruleID }) else { return }
        let shown = pendingDays(for: ruleID) ?? (rule.kind == .repeating ? rule.weekdays : [])
        let ownDay = (rule.trip ?? trip.key).serviceDay.isoWeekday
        let days = AlertDays.toggled(day, in: shown, ownDay: ownDay)
        guard days != shown.sorted() else { return }
        haptics.play(.day)
        want(days, ruleID: ruleID, trip: trip, route: route)
    }

    /// Remove alert in Trip details opened from Schedule (or a notification, a widget, the Live Activity): the alert is
    /// deleted on device at once and on the server in the background, Drop, and Schedule says "Alert removed · Undo".
    func remove(_ rule: AlertRule, trip: Trip?, route: Route?) {
        hideTask?.cancel()
        if wanted?.ruleID == rule.id { wanted = nil }
        offTask = rules.deleteInBackground(rule.id)
        haptics.play(.remove)
        Analytics.track(.alertRemoved(source: .tripDetails))
        show(.removed, trip: trip, route: route, undo: rule)
    }

    /// Undo on "Alert removed": Tap, then the alert back as it was, once its delete is done.
    private func undoRemove() async {
        guard let rule = undoRule else { return }
        haptics.play(.undo)
        dismissCapsule()
        if let offTask { await offTask.value }
        await restore(rule)
    }

    private func restore(_ rule: AlertRule) async {
        guard !(await rules.commit(rule)) else { return }
        haptics.play(.fail)
        show(.failed(.turnOn), trip: nil, route: nil, retry: .restore(rule))
    }

    // MARK: Turning on and off

    /// The new train for an alert whose usual train changed (TT-193): its alert takes over the old one's days (a one-day
    /// alert stays one day) and, once it is on, the old alert goes.
    private func replace(_ old: AlertRule, with trip: Trip, on route: Route) async {
        replacing = nil
        guard await mayAlert(trip, on: route) else { return }
        let id = rules.alert(for: trip, on: route)?.id ?? UUID().uuidString.lowercased()
        let rule = old.kind == .repeating
            ? AlertRule(id: id, kind: .repeating, trip: trip, route: route, weekdays: old.weekdays)
            : AlertRule(id: id, kind: .thisTrip, trip: trip, route: route)
        await turnOn(rule, trip: trip, route: route)
        guard isWorking(trip, on: route), rules.alert(for: trip, on: route)?.id != old.id else { return }
        await rules.delete(old.id)
    }

    /// A card with no alert (TT-189): the repeating alert for the same usual train takes this day too, so the train keeps
    /// one alert; otherwise a new This-trip alert.
    private func newAlert(for trip: Trip, on route: Route) -> AlertRule {
        guard var usual = rules.usualAlert(for: trip, on: route) else { return AlertRule(kind: .thisTrip, trip: trip, route: route) }
        usual.weekdays = Set(usual.weekdays).union([trip.key.serviceDay.isoWeekday]).sorted()
        return usual
    }

    /// Saves the alert switched on, the bell waiting at half strength until the server has it. A capsule already up stays
    /// through the wait, then the new one takes its place. A save that fails shakes the bell (TT-190). Rail joint plays when
    /// On lands, beat 2 on the bell's fill; a save not back 150 ms after the tap plays the soft wait tap first (TT-214).
    private func turnOn(_ rule: AlertRule, trip: Trip, route: Route) async {
        hideTask?.cancel()
        saving = trip.key
        let wait = haptics.play(.wait, after: slowSaveAfter)
        let committed = await rules.commit(rule)
        wait.cancel()
        saving = nil
        guard committed else {
            await refuse(.failed(.turnOn), trip: trip, route: route, retry: .turnOn(trip, route))
            return
        }
        if let alert = rules.alert(for: trip, on: route), !alert.paused, rules.state(of: alert) == .notificationsOff {
            // Turned off in iOS Settings while it saved.
            await refuse(.notificationsOff, trip: trip, route: route)
            return
        }
        guard let saved = rules.alert(for: trip, on: route), !saved.paused, rules.state(of: saved) == .on else {
            // Another save carries it and speaks for itself.
            if let capsule { scheduleHide(capsule) }
            return
        }
        enabledCount += 1
        haptics.play(.railJoint)
        show(.on, trip: trip, route: route, repeats: saved.kind == .repeating ? saved.weekdays : [])
    }

    /// Off keeps what you set up (TT-189): a one-day alert has nothing to keep and is deleted, at once on device (an
    /// unreachable server deletes it with the next call, so this never fails); a repeating one is switched off with its
    /// days, so the bell or its switch brings it back, and goes back on if the server cannot take that.
    private func turnOff(_ rule: AlertRule, trip: Trip, route: Route) async {
        hideTask?.cancel()
        switch rule.kind {
        case .thisTrip:
            // Gone on device now; the bell and Undo answer while the server's delete is on its way, and Undo waits for it.
            offTask = rules.deleteInBackground(rule.id)
            haptics.play(.tap)
            Analytics.track(.alertRemoved(source: .bell))
            show(.off, trip: trip, route: route, undo: rule)
        case .repeating:
            var off = rule
            off.paused = true
            if await rules.commit(off) {
                haptics.play(.tap)
                show(.off, trip: trip, route: route, repeats: rule.weekdays, undo: rule)
            } else {
                haptics.play(.fail)
                show(.failed(.turnOff), trip: trip, route: route, retry: .turnOff(trip, route))
            }
        }
    }

    /// The train's alert is switched on and On.
    private func isWorking(_ trip: Trip, on route: Route) -> Bool {
        guard let alert = rules.alert(for: trip, on: route) else { return false }
        return !alert.paused && rules.state(of: alert) == .on
    }

    /// The bell shakes with the warning haptic (Fail when a save failed, TT-214) and the capsule says why 120 ms later (the
    /// Motion board's Refused).
    private func refuse(_ kind: Capsule.Kind, trip: Trip, route: Route, retry: Retry? = nil) async {
        shakeCounts[trip.key, default: 0] += 1
        refusedCount += 1
        if case .failed = kind { haptics.play(.fail) } else { haptics.play(.warning) }
        dismissCapsule()
        if refusalDelay > .zero { try? await Task.sleep(for: refusalDelay) }
        show(kind, trip: trip, route: route, retry: retry)
    }

    /// A refusal while notifications are off (TT-294, D157): the bell shakes with the warning haptic and, 120 ms later as the
    /// capsule would, the notifications-off sheet rises in its place.
    private func showNotificationsSheet(for trip: Trip, on route: Route, unanswered: Bool) async {
        shakeCounts[trip.key, default: 0] += 1
        refusedCount += 1
        haptics.play(.warning)
        dismissCapsule()
        if refusalDelay > .zero { try? await Task.sleep(for: refusalDelay) }
        sheetCount += 1
        notificationsSheet = NotificationsSheet(id: sheetCount, trip: trip, route: route, unanswered: unanswered)
    }

    // MARK: Days

    private func want(_ days: [Int], ruleID: AlertRule.ID, trip: Trip, route: Route) {
        wanted = WantedDays(ruleID: ruleID, days: days, trip: trip, route: route)
        guard daySaving == nil else { return }
        daySaving = Task { [weak self] in
            _ = await self?.saveWantedDays()
            self?.daySaving = nil
        }
    }

    /// Saves the latest days asked for, one change at a time, until the alert has them. A change the server cannot take
    /// goes back to what was saved, and "Couldn't change days · Try again" takes the panel's place. True when saved.
    @discardableResult
    private func saveWantedDays() async -> Bool {
        while let asked = wanted {
            // Trip details' switch saving: the days go after it, on the alert as it saved it (TT-254).
            if let switchSaving { _ = await switchSaving.value }
            guard let rule = rules.rules.first(where: { $0.id == asked.ruleID }), !Self.rule(rule, has: asked.days, for: asked.trip) else {
                break
            }
            let candidate = AlertRule(
                id: rule.id, kind: asked.days.isEmpty ? .thisTrip : .repeating, trip: asked.trip, route: asked.route,
                weekdays: asked.days, paused: rule.paused
            )
            guard await rules.commit(candidate) else {
                // The alert went back to what was saved. What counts now is the latest ask, which may be newer than the
                // one that failed.
                let latest = wanted ?? asked
                wanted = nil
                guard latest.ruleID == asked.ruleID else {
                    // Another alert's panel asked meanwhile: carry on with it.
                    wanted = latest
                    continue
                }
                if let saved = rules.rules.first(where: { $0.id == latest.ruleID }), Self.rule(saved, has: latest.days, for: latest.trip) {
                    // The rider took the change back before it failed: what was saved is what they want.
                    return true
                }
                haptics.play(.fail)
                show(
                    .failed(.changeDays), trip: latest.trip, route: latest.route,
                    retry: .changeDays(latest.days, ruleID: latest.ruleID, latest.trip, latest.route)
                )
                return false
            }
            // Nothing newer was asked while it saved.
            if wanted == asked { break }
        }
        wanted = nil
        return true
    }

    /// The alert repeats on exactly these days, or with none is the one-day alert for this train.
    private static func rule(_ rule: AlertRule, has days: [Int], for trip: Trip) -> Bool {
        days.isEmpty ? rule.kind == .thisTrip && rule.trip == trip.key : rule.kind == .repeating && rule.weekdays == days.sorted()
    }

    // MARK: Showing

    private func show(
        _ kind: Capsule.Kind, trip: Trip?, route: Route?, repeats: [Int] = [], undo: AlertRule? = nil, retry: Retry? = nil
    ) {
        capsuleCount += 1
        let next = Capsule(id: capsuleCount, kind: kind, trip: trip, route: route, repeats: repeats)
        capsule = next
        undoRule = undo
        self.retry = retry
        panelRuleID = nil
        replacing = nil
        scheduleHide(next)
    }

    private func scheduleHide(_ capsule: Capsule) {
        hideTask?.cancel()
        guard capsule.kind != .newTrain else { return }
        let duration = capsule.hasAction ? actionDuration : plainDuration
        let id = capsule.id
        hideTask = Task { [weak self] in
            try? await Task.sleep(for: duration)
            guard !Task.isCancelled, let self, let shown = self.capsule, shown.id == id, !shown.isPanelOpen else { return }
            self.dismissCapsule()
        }
    }
}

// MARK: Words

extension AlertBellModel.Capsule.Kind {
    /// The glyph at the capsule's start: the filled bell, the outline, the exclamation mark, the crossed bell or the tick.
    var glyph: CapsuleGlyph {
        switch self {
        case .on: .bellOn
        case .off, .newTrain, .removed: .bellOff
        case .failed: .failed
        case .notificationsOff: .notificationsOff
        case .notificationsOn: .confirmed
        }
    }
}

extension AlertBellModel.Capsule {
    /// The capsule's one line (the spec board's Words). A one-day alert for a train on another day than `today` names the
    /// day: "In My trains · Fri 7:32 AM".
    func words(_ formatter: some TimeFormatting, today: ServiceDay) -> String {
        let time = trip.map { formatter.time($0.scheduledDeparture) } ?? ""
        switch kind {
        case .on where !repeats.isEmpty:
            return String(format: String(localized: "capsule.on_repeating"), time, AlertDays.summary(of: repeats) ?? "")
        case .on:
            guard let day = trip?.key.serviceDay, day != today else { return String(format: String(localized: "capsule.on"), time) }
            let dayTime = String(format: String(localized: "capsule.day_time"), day.weekdayShort, time)
            return String(format: String(localized: "capsule.on"), dayTime)
        case .off where !repeats.isEmpty:
            return String(format: String(localized: "capsule.off_all_days"), time)
        case .off:
            return String(format: String(localized: "capsule.off"), time)
        case .failed(.turnOn):
            return String(localized: "capsule.failed_on")
        case .failed(.changeDays):
            return String(localized: "capsule.failed_days")
        case .failed(.turnOff):
            return String(localized: "capsule.failed_off")
        case .notificationsOff:
            return String(localized: "capsule.notifications_off")
        case .notificationsOn:
            return String(localized: "alerts.notifications_on")
        case .newTrain:
            return String(localized: "capsule.new_train")
        case .removed:
            return String(localized: "capsule.removed")
        }
    }

    /// The day panel's line: "7:32 AM · Mon to Fri"; with no day lit, "7:32 AM · Today only" (Tomorrow only, Fri 6 only).
    func panelWords(_ formatter: some TimeFormatting, today: ServiceDay) -> String {
        guard let trip else { return "" }
        let day = trip.key.serviceDay
        let days = AlertDays.summary(of: panelDays ?? []) ?? {
            if day == today { return String(localized: "alerts.today_only") }
            if day == today.adding(days: 1) { return String(localized: "alert.days.tomorrow_only") }
            return String(format: String(localized: "alert.days.date_only"), day.weekdayShort, day.day)
        }()
        return String(format: String(localized: "capsule.panel"), formatter.time(trip.scheduledDeparture), days)
    }

    /// Trip details shows only what its bar cannot say (TT-192): a refusal, a failed save and the day panel. The bar itself
    /// says Alert on and off.
    var showsInTripDetails: Bool {
        switch kind {
        case .failed, .notificationsOff: true
        case .on: isPanelOpen
        case .off, .notificationsOn, .newTrain, .removed: false
        }
    }

    /// The action's words: Repeat, Undo, Try again or Turn on.
    var actionKey: String? {
        guard hasAction else { return nil }
        return switch kind {
        case .on: "alert.repeat"
        case .off, .removed: "button.undo"
        case .failed: "button.try_again"
        case .notificationsOff: "capsule.turn_on"
        case .newTrain: "button.cancel"
        case .notificationsOn: nil
        }
    }
}
