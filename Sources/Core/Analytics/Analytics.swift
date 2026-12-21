import Foundation

/// One product analytics event (TT-208, D92): a snake_case name and flat properties. Every event and property is listed
/// in `docs/ANALYTICS.md`, which is what anyone reading the data (Claude included) reads first. Events are anonymous: no
/// name, email, push token, installation id, location or free text ever goes in one.
struct AnalyticsEvent: Equatable, Sendable {
    let name: String
    let properties: [String: AnalyticsValue]

    init(_ name: String, _ properties: [String: AnalyticsValue] = [:]) {
        self.name = name
        self.properties = properties
    }

    /// The events that say the rider saw something on screen (TT-285): they go only while the app is on screen
    /// (`Analytics`), never from a launch iOS made unseen. `$screen` follows the same rule.
    static let seenOnScreen: Set<String> = [
        "launch_splash_ended", "offline_shown", "boarding_shown", "train_departed", "weather_unavailable",
        "feedback_nudge_shown", "refund_strip_shown", "schedule_hitch", "first_train_strip_shown",
    ]

    var saysSeen: Bool { Self.seenOnScreen.contains(name) }
}

enum AnalyticsValue: Equatable, Sendable {
    case string(String)
    case int(Int)
    case bool(Bool)

    /// The value as the SDK takes it.
    var raw: Any {
        switch self {
        case .string(let value): value
        case .int(let value): value
        case .bool(let value): value
        }
    }
}

/// `route_swapped`'s `auto` (TT-265, D135): Nearest station first could turn the route (`on`; the button carries AUTO once
/// the app has turned it), a choice of the rider's held it back (`held`: the hand hold or the Undo hour), or it reads off
/// (`off`).
enum SwapAuto: String, Sendable {
    case on, held, off
}

/// The screens `$screen` names; SwiftUI screens are named by us, never by the SDK's view-controller names.
enum AnalyticsScreen: String, Sendable {
    case schedule
    /// The first launch (TT-206, D94): the welcome and its two steps.
    case welcome
    case routeForm = "route_form"
    case alerts
    case settings
    case tripDetails = "trip_details"
    case lineNotices = "line_notices"
}

/// Where the analytics go: PostHog in TestFlight and App Store builds with a project token (`PostHogAnalytics`), nothing
/// anywhere else. View models and rules call `Analytics.track`, so tests record the events with a fake.
@MainActor
protocol AnalyticsTracking: AnyObject {
    func track(_ event: AnalyticsEvent)
    func screen(_ screen: AnalyticsScreen)
}

/// The one tracker for the app. Silent until `AppDelegate` starts PostHog; tests swap in `RecordingAnalytics`.
///
/// Only while on screen (TT-285): iOS starts the app unseen (a push, a location wake, an update), and such a launch sent
/// `$screen`, `launch_splash_ended`, `offline_shown` and `boarding_shown` with no `Application Opened`. So `$screen` and
/// every event that says the rider saw something (`AnalyticsEvent.saysSeen`) go only while the app's scene is in the
/// foreground; nothing is kept to send later. Work the app does unseen (`auto_ride_checked`, `ride_started`, `ride_ended`)
/// goes as before.
@MainActor
enum Analytics {
    /// Set by hand (tests) it follows no scene, so everything goes; `start(_:)` follows the scene.
    static var tracker: (any AnalyticsTracking)? {
        didSet {
            sceneOnScreen = nil
            screenSent = nil
        }
    }
    /// The screen on top, as last named by `screen(_:)`; interest taps say where they happened (TT-209).
    private(set) static var currentScreen: AnalyticsScreen?
    /// Whether the app's scene is in the foreground, as `RootView` last said; nil where no scene is followed (tests,
    /// previews and Debug builds, which send nothing).
    private static var sceneOnScreen: Bool?
    /// The screen last sent, so coming on screen names the one on top once.
    private static var screenSent: AnalyticsScreen?

    /// The rider can see the app: true where no scene is followed.
    static var isOnScreen: Bool { sceneOnScreen ?? true }

    /// The launch's tracker, following the scene: nothing is on screen until `RootView` says so.
    static func start(_ tracker: any AnalyticsTracking) {
        self.tracker = tracker
        sceneOnScreen = false
    }

    static func track(_ event: AnalyticsEvent) {
        guard isOnScreen || !event.saysSeen else { return }
        tracker?.track(event)
    }

    static func screen(_ screen: AnalyticsScreen) {
        currentScreen = screen
        guard isOnScreen else { return }
        screenSent = screen
        tracker?.screen(screen)
    }

    /// `RootView`'s scene came into the foreground (active, or inactive as during a cold start or under Control Center) or
    /// went to the background. Coming on screen names the screen on top, unless it was the last one sent: a cold start
    /// names its first screen before the scene is up, and a return from the background to the same screen names nothing,
    /// as before.
    static func sceneChanged(onScreen: Bool) {
        guard sceneOnScreen != nil else { return }
        sceneOnScreen = onScreen
        if onScreen, let currentScreen, currentScreen != screenSent { screen(currentScreen) }
    }
}

// MARK: - The events (docs/ANALYTICS.md)

/// `schedule_hitch`'s `phase` (TT-293, D156): the open's arrival, or a scroll by hand.
enum ScheduleHitchPhase: String, Sendable {
    case arrival, scroll
}

/// How Trip details was opened.
enum TripOpenSource: String, Sendable {
    /// A card on Schedule; `notification` an alert's tap; `ride` the ride strip; `departure` the countdown strip or the
    /// Live Activity before departure; `link` a `traintimes://trip` link, a widget's train (TT-182). `detection`, the
    /// background question's notification, went with train detection (TT-243, D120). `alerts` a card on the Alerts tab
    /// (TT-253, D129). `shared_link` a shared train's traintimes.ca link, opened by a friend who has the app (TT-291, D160).
    case schedule, notification, ride, departure, link, alerts
    case sharedLink = "shared_link"
}

/// Where the share button was (TT-291, D160): the ride screen or Trip details.
enum ShareSurface: String, Sendable {
    case ride, trip
}

/// How a ride started. Saved with the ride (`SavedRide.startSource`), so `ride_ended` can say it after a relaunch.
enum RideStartSource: String, Codable, Sendable {
    /// "I'm on board" in Trip details.
    case onBoard = "on_board"
    /// Yes on the train detection question on Schedule. Retired with train detection (TT-243, D120): kept so a ride saved by
    /// an older build still decodes; nothing sends it.
    case detection
    /// Start On board on the background question's notification (TT-176). Retired like `detection`.
    case notification
    /// Yes on the departure question: the Live Activity card, its notification or Schedule's strip (TT-231).
    case departure
    /// By itself, on an alerted train the phone left the station with (TT-242, D120, `AutoRideWatch`).
    case auto
}

/// Where an alert was removed.
enum AlertRemoveSource: String, Sendable {
    case bell
    case alertsTab = "alerts_tab"
    /// Remove alert in Trip details opened from anywhere but the Alerts tab (TT-254).
    case tripDetails = "trip_details"
}

/// How the notifications-off sheet closed (TT-294, D157).
enum NotificationsSheetAnswer: String, Sendable {
    /// Turn on in iOS Settings: the app's page in iOS Settings opened.
    case settings
    case notNow = "not_now"
    /// Swiped down.
    case dismissed
}

/// Where the notifications-off sheet rose (TT-294, D157): over Schedule, the My trains tab, or Trip details.
enum NotificationsSheetSource: String, Sendable {
    case schedule
    case alertsTab = "alerts_tab"
    case tripDetails = "trip_details"
}

/// Where the My train sheet opened from (TT-274, D142): Add saved the train first, or the train was already in My trains.
enum MyTrainSheetSource: String, Sendable {
    case add, saved
}

/// The My trains control that opened the sheet: the round bell beside "I’m on board", or the wide bottom button.
enum MyTrainForm: String, Sendable {
    case bell, button
}

extension AnalyticsEvent {
    /// A route shown on Schedule: the first one (first use) or a change from the station picker or Recent. `restored` is
    /// the route saved before this install sent any route, counted once at launch (TT-217, `RouteCount`).
    static func routeSet(_ route: Route, isFirst: Bool, restored: Bool = false) -> Self {
        var properties: [String: AnalyticsValue] = [
            "from": .string(route.from.id), "to": .string(route.to.id), "is_first": .bool(isFirst)
        ]
        if let line = route.line { properties["line"] = .string(line.id) }
        if restored { properties["restored"] = .bool(true) }
        return Self("route_set", properties)
    }

    /// What Schedule could not reach (TT-217).
    enum OfflineKind: String, Sendable {
        /// Live status: the timetable shows, marked Offline.
        case live
        /// The first timetable could not download: "Couldn’t load the timetable".
        case timetable
    }

    /// Schedule turned Offline, once per turn into that state, never on each poll (TT-217).
    static func offlineShown(_ kind: OfflineKind) -> Self {
        Self("offline_shown", ["kind": .string(kind.rawValue)])
    }

    static let routeSwapped = Self("route_swapped")

    /// Schedule's swap button (TT-265, D135): `auto` says what Nearest station first stood at when the rider swapped, so
    /// the data shows whether riders fight the automatic choice. Nil (the route form, a test with no look) sends none.
    static func routeSwapped(auto: SwapAuto?) -> Self {
        guard let auto else { return routeSwapped }
        return Self("route_swapped", ["auto": .string(auto.rawValue)])
    }

    /// The weather sheet opened from the tile on Schedule (TT-226): the day (0 is Today) and the sheet's first line.
    static func weatherOpened(dayOffset: Int, cue: WeatherCue) -> Self {
        Self("weather_opened", ["day_offset": .int(dayOffset), "cue": .string(cue.rawValue)])
    }

    /// The weather tile turned grey, at most once per Schedule visit (TT-226).
    static func weatherUnavailable(_ reason: WeatherUnavailable) -> Self {
        Self("weather_unavailable", ["reason": .string(reason.rawValue)])
    }

    /// A frame on Schedule came 250 ms or more after the one before it, during an arrival or a scroll by hand (TT-293, D156),
    /// at most once per app open: `ms` rounded to 50, `turned` when the route turned in that arrival, `cards` the trains the
    /// day shows. No station, route, line or place.
    static func scheduleHitch(phase: ScheduleHitchPhase, ms: Int, turned: Bool, cards: Int) -> Self {
        Self("schedule_hitch", [
            "phase": .string(phase.rawValue), "ms": .int(ms), "turned": .bool(turned), "cards": .int(cards),
        ])
    }

    /// The saved route's launch splash lifting over Schedule (TT-227): `schedule_ready` is false while Schedule still showed
    /// "Loading timetable"; `full` is the slower first-launches pace.
    static func launchSplashEnded(scheduleReady: Bool, full: Bool) -> Self {
        Self("launch_splash_ended", ["schedule_ready": .bool(scheduleReady), "full": .bool(full)])
    }

    /// What took Schedule back to today at Now.
    enum BackToNowSource: String, Sendable {
        /// The Schedule tab tapped again.
        case tab
        /// The app back in the foreground after more than 10 min away (TT-222), also when Schedule's tab comes back
        /// only after it (TT-246).
        case reopen
        /// Schedule's tab back after more than 10 min on another tab, with the app in front all along (TT-246).
        case otherTab = "other_tab"
    }

    /// Back to today at Now.
    static func backToNow(_ source: BackToNowSource) -> Self {
        Self("back_to_now", ["source": .string(source.rawValue)])
    }

    /// A day picked on the day strip, counted from today (-1 is yesterday).
    static func dayChanged(offset: Int) -> Self {
        Self("day_changed", ["offset": .int(offset)])
    }

    static func tripOpened(source: TripOpenSource, isToday: Bool) -> Self {
        Self("trip_opened", ["source": .string(source.rawValue), "is_today": .bool(isToday)])
    }

    /// An Alerts card's "See trains" (TT-253, D129): Schedule opens on the alert's route and its train's day. Whether that
    /// day is today, whether Schedule's route changed for it and whether the alert is switched on; no station.
    static func alertShownInSchedule(isToday: Bool, routeChanged: Bool, isOn: Bool) -> Self {
        Self("alert_shown_in_schedule", [
            "is_today": .bool(isToday), "route_changed": .bool(routeChanged), "is_on": .bool(isOn)
        ])
    }

    /// An alert saved and kept: turned on or off, its days changed, or a new one.
    static func alertSaved(_ rule: AlertRule, isNew: Bool) -> Self {
        Self("alert_saved", [
            "is_on": .bool(!rule.paused), "repeats": .bool(rule.kind == .repeating),
            "days": .int(rule.weekdays.count), "is_new": .bool(isNew)
        ])
    }

    static func alertRemoved(source: AlertRemoveSource) -> Self {
        Self("alert_removed", ["source": .string(source.rawValue)])
    }

    /// The answer to the iOS notification prompt, sent each time the app asks iOS: `allowed`, `denied`, or `unanswered`
    /// when iOS kept no answer (still not asked after the ask, seen on iOS 27; TT-294, D157). iOS's own reply rides along
    /// where it gave one (TT-296): `granted`, `error` ("domain code", when the ask threw) and `ms` (how long it took).
    static func notificationPermission(_ permission: NotificationPermission, reply: PermissionReply = PermissionReply()) -> Self {
        let result = switch permission {
        case .allowed: "allowed"
        case .off: "denied"
        case .notAsked: "unanswered"
        }
        var properties: [String: AnalyticsValue] = ["result": .string(result)]
        if let granted = reply.granted { properties["granted"] = .bool(granted) }
        if let error = reply.error { properties["error"] = .string(error) }
        if let milliseconds = reply.milliseconds { properties["ms"] = .int(milliseconds) }
        return Self("notification_permission", properties)
    }

    /// The notifications-off sheet closed (TT-294, D157): Turn on in iOS Settings, Not now or a swipe down, where it rose,
    /// and whether iOS had kept no answer to its dialog.
    static func notificationsSheetAnswered(
        _ answer: NotificationsSheetAnswer, source: NotificationsSheetSource, unanswered: Bool
    ) -> Self {
        Self("notifications_sheet_answered", [
            "answer": .string(answer.rawValue), "source": .string(source.rawValue), "unanswered": .bool(unanswered)
        ])
    }

    /// A notification tapped: an alert (`alert`), or the departure question (`departure`, with its action, TT-231).
    static func notificationOpened(kind: String, action: String = "open") -> Self {
        Self("notification_opened", ["kind": .string(kind), "action": .string(action)])
    }

    /// Yes or No on "On board?" when an alerted train left (TT-231, D110): the Live Activity card, the notification sent
    /// when there is no card, or Schedule's strip.
    static func departureQuestionAnswered(yes: Bool, surface: DepartureQuestion.Surface) -> Self {
        Self("departure_question_answered", ["answer": .string(yes ? "yes" : "no"), "surface": .string(surface.rawValue)])
    }

    /// A train first shows Boarding (TT-233, D114), once per train per day (`BoardingShown`): the whole minutes before its
    /// scheduled time (negative once past it) and where the rider saw it. No station (TT-234, D116).
    static func boardingShown(minutesBefore: Int, surface: BoardingShown.Surface) -> Self {
        Self("boarding_shown", ["minutes_before": .int(minutesBefore), "surface": .string(surface.rawValue)])
    }

    /// Schedule's next train turned Departed while the rider watched (TT-233, D114): what said so (its position moved off,
    /// the feed dropped the station, or the clock with no position) and the whole seconds after its scheduled time.
    static func trainDeparted(source: BoardingRule.Source, secondsAfter: Int) -> Self {
        Self("train_departed", ["source": .string(source.rawValue), "seconds_after": .int(secondsAfter)])
    }

    /// `plan`: the ride's plan, for the express tag and how many stations it passes without stopping (TT-232). A ride that
    /// started by itself (`auto`, TT-242, D120) carries `seconds_after` instead, the whole seconds from the train leaving to
    /// the start, and nothing about the train.
    static func rideStarted(source: RideStartSource, demo: Bool, plan: RidePlan? = nil, secondsAfter: Int? = nil) -> Self {
        if source == .auto {
            return Self("ride_started", [
                "source": .string(source.rawValue), "demo": .bool(demo), "seconds_after": .int(secondsAfter ?? 0),
            ])
        }
        return Self("ride_started", [
            "source": .string(source.rawValue), "demo": .bool(demo),
            "express": .bool(plan?.isExpress ?? false), "skipped_stations": .int(plan?.skipped.count ?? 0),
        ])
    }

    /// `atStop`: the train was at your stop when the ride ended (Done there, or the end 2 min after it), so Done does not
    /// read as giving up (TT-221). `watchedSeconds` and `opens`: how long, in whole seconds, and how many times the ride
    /// screen was on screen during the ride (TT-224, D106). `source`: how the ride started (TT-242), left out for a ride
    /// saved before the app kept it. `surface`: where Not on it was tapped (TT-243, D120: `card` or `ride`), on `not_on_it`
    /// only; `auto_undone` has none, since what undid it would say where the rider is.
    static func rideEnded(
        _ reason: RideEndReason, source: RideStartSource? = nil, atStop: Bool = false, watchedSeconds: Int = 0, opens: Int = 0,
        autoOpens: Int = 0, surface: RideEndSurface? = nil
    ) -> Self {
        let name = switch reason {
        case .byRider: "by_rider"
        case .arrived: "arrived"
        case .leftTheLine: "left_the_line"
        case .cancelled: "cancelled"
        case .notOnIt: "not_on_it"
        case .autoUndone: "auto_undone"
        case .wrongTrain: "wrong_train"
        }
        var properties: [String: AnalyticsValue] = [
            "reason": .string(name), "at_stop": .bool(atStop), "watched_seconds": .int(watchedSeconds), "opens": .int(opens),
            "auto_opens": .int(autoOpens),
        ]
        if let source { properties["source"] = .string(source.rawValue) }
        if reason == .notOnIt, let surface { properties["surface"] = .string(surface.rawValue) }
        return Self("ride_ended", properties)
    }

    /// A wrong train warning showed (TT-250, D127), once per warning: why, what told, how the ride started (`alert`: no ride
    /// yet), how it reached the rider (`app` in front, `card` with five buzzes, `notification`), the whole seconds from the
    /// first moving fix and whether it was the Testing demo. No station, line, trip or place: it says the rider just left
    /// their station in another train.
    static func wrongTrainWarned(_ warning: WrongTrainWarning, shown: WrongTrainShown) -> Self {
        Self("wrong_train_warned", [
            "reason": .string(warning.reason.rawValue), "evidence": .string(warning.evidence.rawValue),
            "source": .string(warning.source.rawValue), "shown": .string(shown.rawValue),
            "seconds_after": .int(warning.secondsAfter), "demo": .bool(warning.isDemo),
        ])
    }

    /// The first way a wrong train warning ended (TT-250, D127), once per warning; `surface` on `fine` and `trains` only;
    /// `seconds`: how long it was up, in whole seconds. No station, line, trip or place.
    static func wrongTrainAnswered(
        _ answer: WrongTrainAnswer, surface: WrongTrainSurface? = nil, seconds: Int, demo: Bool
    ) -> Self {
        var properties: [String: AnalyticsValue] = [
            "answer": .string(answer.rawValue), "seconds": .int(seconds), "demo": .bool(demo),
        ]
        if answer == .fine || answer == .trains, let surface { properties["surface"] = .string(surface.rawValue) }
        return Self("wrong_train_answered", properties)
    }

    /// A wrong train check closed (TT-251, D127), once per train and day: what it found (`warned`, `with_train`, `no_match`,
    /// `stayed`), how the rider was tied to the train (`alert`, `on_board`, `departure`) and, on `warned` and `with_train`,
    /// the whole seconds from the first moving fix to the verdict. No station, line, trip or place.
    static func wrongTrainChecked(_ result: WrongTrainCheckResult) -> Self {
        var properties: [String: AnalyticsValue] = [
            "outcome": .string(result.outcome.rawValue), "source": .string(result.source.rawValue),
        ]
        if result.outcome == .warned || result.outcome == .withTrain, let seconds = result.seconds {
            properties["seconds"] = .int(seconds)
        }
        return Self("wrong_train_checked", properties)
    }

    /// The automatic ride's watch on an alerted train finished (TT-242, D120), once per train and day: how (`outcome`), why
    /// it could not tell (`reason`, on `unsure` only), the whole seconds after the train left (when it had left) and
    /// whether it was the Testing demo; how it was armed (`armed`, TT-243: `open`, `wake` or `card`). No station, line,
    /// trip or place.
    static func autoRideChecked(_ check: AutoRideCheck, demo: Bool) -> Self {
        var properties: [String: AnalyticsValue] = ["outcome": .string(check.outcome.rawValue), "demo": .bool(demo)]
        if check.outcome == .unsure, let reason = check.reason { properties["reason"] = .string(reason.rawValue) }
        if let seconds = check.secondsAfter { properties["seconds_after"] = .int(seconds) }
        if let armed = check.armed { properties["armed"] = .string(armed.rawValue) }
        return Self("auto_ride_checked", properties)
    }

    /// A ride that ended at your stop 15 min or more late was kept for the money back strip (TT-289, D155): the minutes
    /// late by the ride's own measure, and whether it was the demo ride with Arrives late. No station, line or trip.
    static func lateRideNoted(minutesLate: Int, demo: Bool) -> Self {
        Self("late_ride_noted", ["minutes_late": .int(minutesLate), "demo": .bool(demo)])
    }

    /// The money back strip on Schedule, once per arrival it shows on.
    static func refundStripShown(demo: Bool) -> Self {
        Self("refund_strip_shown", ["demo": .bool(demo)])
    }

    /// The strip's answer: `see_how` (opens the sheet) or `not_now` (hides it for 3 days, then the second one ends it).
    static func refundStripAnswered(_ answer: String, demo: Bool) -> Self {
        Self("refund_strip_answered", ["answer": .string(answer), "demo": .bool(demo)])
    }

    /// The first train strip was on screen (TT-288, D159): once per install.
    static var firstTrainStripShown: Self {
        Self("first_train_strip_shown")
    }

    /// The first train strip's answer: `show_me` (its first tap only; the strip stays), `not_now`, or `saved` (the first
    /// train in My trains, kept by the server, after the strip had shown).
    static func firstTrainStripAnswered(_ answer: String) -> Self {
        Self("first_train_strip_answered", ["answer": .string(answer)])
    }

    /// The sheet's "Claim on GO’s site": traintimes.ca/refund opened, which forwards to GO's claim page.
    static func refundClaimOpened(demo: Bool) -> Self {
        Self("refund_claim_opened", ["demo": .bool(demo)])
    }

    /// The sheet's "Copy trip details": the trip's lines are on the pasteboard.
    static func refundDetailsCopied(demo: Bool) -> Self {
        Self("refund_details_copied", ["demo": .bool(demo)])
    }

    /// The arrival wish on screen with the app active, once per ride (TT-223, D103).
    static func arrivalWishShown(_ wish: ArrivalWish, demo: Bool) -> Self {
        Self("arrival_wish_shown", ["wish": .string(wish.id), "period": .string(wish.period.rawValue), "demo": .bool(demo)])
    }

    /// The arrival wish went onto the Live Activity at your stop, once per ride (TT-229, D108).
    static func arrivalWishLockScreen(_ wish: ArrivalWish, demo: Bool) -> Self {
        Self("arrival_wish_lock_screen", ["wish": .string(wish.id), "period": .string(wish.period.rawValue), "demo": .bool(demo)])
    }

    /// The first way the arrival wish left the screen, once per ride: `seconds` on screen (120 at most) and `taps` on it.
    static func arrivalWishClosed(
        _ wish: ArrivalWish, close: ArrivalWish.Close, seconds: Int, taps: Int, demo: Bool
    ) -> Self {
        Self("arrival_wish_closed", [
            "wish": .string(wish.id), "close": .string(close.rawValue), "seconds": .int(seconds), "taps": .int(taps),
            "demo": .bool(demo),
        ])
    }

    /// A tap on the ride screen's folded stop card opened every stop or folded them again (TT-271, D139).
    static func rideStopsToggled(open: Bool, stops: Int) -> Self {
        Self("ride_stops_toggled", ["open": .bool(open), "stops": .int(stops)])
    }

    /// The My train sheet opened on Trip details (TT-274, D142): after Add, or from the green bell or "In My trains";
    /// `repeats` says whether the train repeats on days as it opens.
    static func myTrainSheetOpened(source: MyTrainSheetSource, form: MyTrainForm, repeats: Bool) -> Self {
        Self("my_train_sheet_opened", [
            "source": .string(source.rawValue), "form": .string(form.rawValue), "repeats": .bool(repeats)
        ])
    }

    /// Trip details' stops card opened or folded (TT-274): `stops`, the stations on the trip.
    static func tripStopsToggled(open: Bool, stops: Int) -> Self {
        Self("trip_stops_toggled", ["open": .bool(open), "stops": .int(stops)])
    }

    /// Directions opened a maps app (TT-188; `app` and `asked` since TT-276, D144): `asked`, "Open directions in" showed
    /// first.
    static func directionsOpened(app: MapsApp, asked: Bool) -> Self {
        Self("directions_opened", ["app": .string(app.rawValue), "asked": .bool(asked)])
    }

    /// A maps app chosen in "Open directions in" (TT-276, D144), after a Directions tap or on Settings › Maps app.
    static func mapsAppChosen(_ app: MapsApp, source: MapsChoiceSource) -> Self {
        Self("maps_app_chosen", ["app": .string(app.rawValue), "source": .string(source.rawValue)])
    }

    /// A tap on a widget opened the app (TT-183; the Lock Screen sizes, TT-184): which widget, what it opened (`trip` Trip
    /// details, `route` Schedule, `alerts` the Alerts tab) and the widget's Show (`mode`: `my_trains` or `route`, TT-257).
    static func widgetOpened(_ widget: WidgetKind, target: WidgetOpenTarget, mode: WidgetMode) -> Self {
        Self("widget_opened", [
            "widget": .string(widget.rawValue), "target": .string(target.rawValue), "mode": .string(mode.rawValue),
        ])
    }

    /// The placed widgets, when their counts change (`WidgetsPlacedCount`): the Home Screen's two, Next train's three Lock
    /// Screen sizes together as `lock` (TT-184), and how many of them all show My trains and A route (TT-257).
    static func widgetsPlaced(
        nextTrain: Int, departures: Int, lock: Int, myTrains: Int, route: Int, large: Int = 0, twoRoutes: Int = 0
    ) -> Self {
        Self("widgets_placed", [
            "next_train": .int(nextTrain), "departures": .int(departures), "lock": .int(lock), "my_trains": .int(myTrains),
            "route": .int(route), "large": .int(large), "two_routes": .int(twoRoutes),
        ])
    }

    static func feedbackSent(_ kind: FeedbackKind, withEmail: Bool) -> Self {
        Self("feedback_sent", ["kind": .string(kind.rawValue), "with_email": .bool(withEmail)])
    }

    /// Schedule's Feedback button started asking (TT-228, TT-252): `count` is which showing this is on the install;
    /// `reason` is `open`, `repeat` or `testing`.
    static func feedbackNudgeShown(count: Int, reason: FeedbackNudgeReason) -> Self {
        Self("feedback_nudge_shown", ["count": .int(count), "reason": .string(reason.rawValue)])
    }

    /// The feedback sheet opened (TT-228): `after_nudge` within 60 s of the button asking; `nudges_seen`, the showings so far.
    static func feedbackOpened(source: FeedbackOpenSource, afterNudge: Bool, nudgesSeen: Int) -> Self {
        Self("feedback_opened", [
            "source": .string(source.rawValue), "after_nudge": .bool(afterNudge), "nudges_seen": .int(nudgesSeen)
        ])
    }

    /// Taps on one information-only element (TT-209): `count` taps in a row, each within 2 s of the one before.
    static func interestTapped(element: String, screen: String, count: Int) -> Self {
        Self("interest_tapped", ["element": .string(element), "screen": .string(screen), "count": .int(count)])
    }

    /// `from` is `intro` when the change was made on a feature's page (TT-262, D134); nil leaves it out (a one-time strip's
    /// Turn off).
    static func settingChanged(_ setting: String, value: String, from: String? = nil) -> Self {
        var properties: [String: AnalyticsValue] = ["setting": .string(setting), "value": .string(value)]
        if let from { properties["from"] = .string(from) }
        return Self("setting_changed", properties)
    }

    /// A feature's page opened from Settings' film or its row (TT-262, D134).
    static func featureIntroOpened(_ feature: IntroFeature, source: IntroSource, placed: Int? = nil) -> Self {
        var properties: [String: AnalyticsValue] = ["feature": .string(feature.rawValue), "source": .string(source.rawValue)]
        // Widgets' page (TT-263): how many widgets are placed, when WidgetKit has said.
        if let placed { properties["placed"] = .int(placed) }
        return Self("feature_intro_opened", properties)
    }

    /// A feature's page closed: how many of its three steps showed, whether the rider moved one, how long it was open and
    /// what the button did last.
    static func featureIntroClosed(
        _ feature: IntroFeature, stepsSeen: Int, byHand: Bool, seconds: Int, outcome: IntroOutcome
    ) -> Self {
        Self(
            "feature_intro_closed",
            [
                "feature": .string(feature.rawValue), "steps_seen": .int(stepsSeen), "by_hand": .bool(byHand),
                "seconds": .int(seconds), "outcome": .string(outcome.rawValue),
            ]
        )
    }

    /// Settings opened a page outside the app: Privacy, Schedule data, or the app's page in iOS Settings.
    static func settingsLinkOpened(_ link: SettingsLink) -> Self {
        Self("settings_link_opened", ["link": .string(link.rawValue)])
    }

    /// The share button was tapped and iOS's share sheet opens (TT-291, D160). `riding`: a ride runs on the phone (always
    /// on the ride screen). No station, line or trip.
    static func trainShareOpened(surface: ShareSurface, riding: Bool) -> Self {
        Self("train_share_opened", ["surface": .string(surface.rawValue), "riding": .bool(riding)])
    }

    /// The share sheet reported the train was sent; never which app it went with.
    static func trainShared(surface: ShareSurface) -> Self {
        Self("train_shared", ["surface": .string(surface.rawValue)])
    }

    /// iOS's rating prompt was asked for (TT-287, D153): the moment, the days of use and the rides that reached your stop.
    /// iOS says neither whether it showed the prompt nor what was rated.
    static func ratingPromptRequested(moment: RatingMoment, daysUsed: Int, rides: Int) -> Self {
        Self("rating_prompt_requested", [
            "moment": .string(moment.rawValue), "days_used": .int(daysUsed), "rides": .int(rides),
        ])
    }
}

/// What a widget's tap opened (`widget_opened`, TT-183, TT-257).
enum WidgetOpenTarget: String, Sendable {
    case trip, route, alerts
}
