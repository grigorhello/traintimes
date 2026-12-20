import Foundation

/// A feature Settings introduces with its own page and a slide in the film (TT-262, D134). The raw value is the analytics
/// name (`feature_intro_opened`'s `feature`); TT-263 added Widgets and TT-264 the Lock Screen card. The code keeps the old
/// names (`auto_direction`, `auto_ride` in `setting_changed`); riders read "Nearest station first" and "Ride starts by
/// itself".
enum IntroFeature: String, CaseIterable, Hashable, Sendable {
    /// Automatic direction (TT-234, D116).
    case nearestStation = "nearest_station"
    /// Automatic ride (TT-242, TT-243, D120).
    case autoRide = "auto_ride"
    /// The Live Activity on the Lock Screen and in the Dynamic Island, the alerted train's countdown and the ride (TT-264,
    /// D136).
    case lockCard = "lock_card"
    /// The Home and Lock Screen widgets (TT-263): how to add one, and how many are placed.
    case widgets
}

/// What a feature's row says: "On", "Off" or "Needs your location"; for the Lock Screen card "Off in iOS Settings"; for
/// Widgets "2 placed" or "None yet".
enum FeatureState: Equatable, Sendable {
    case on, off, needsLocation
    /// Live Activities are turned off for the app in iOS Settings (TT-264).
    case offInIOS
    /// Widgets (TT-263): how many are placed; nil until WidgetKit has said, when the row shows nothing.
    case placed(Int?)

    var word: String {
        switch self {
        case .on: String(localized: "settings.state.on")
        case .off: String(localized: "settings.state.off")
        case .needsLocation: String(localized: "settings.state.needs_location")
        case .offInIOS: String(localized: "settings.state.off_in_ios")
        case .placed(.none): ""
        case .placed(.some(0)): String(localized: "settings.widgets.none")
        case .placed(let count?): String(format: String(localized: "settings.widgets.placed"), count)
        }
    }

    /// The film rests on a feature that is not set up: anything but On, and Widgets with none placed. A count WidgetKit
    /// has not given counts as set up, so the film never rests on what it cannot tell.
    var isSetUp: Bool {
        switch self {
        case .on: true
        case .off, .needsLocation, .offInIOS: false
        case .placed(let count): count.map { $0 > 0 } ?? true
        }
    }
}

/// Where a feature's page was opened from (`feature_intro_opened`'s `source`): Settings' film or row, the sheet that rises
/// after the route first turns by itself (`first_turn`, TT-265, D135), or the first train strip's "Show me" (`first_train`,
/// TT-288, D157).
enum IntroSource: String, Hashable, Sendable {
    case film, row
    case firstTurn = "first_turn"
    case firstTrain = "first_train"
}

/// How the rider left a feature's page (`feature_intro_closed`'s `outcome`): the last thing the button did, else back.
enum IntroOutcome: String, Sendable {
    case turnedOn = "turned_on"
    case turnedOff = "turned_off"
    /// A page with nothing to turn on (Widgets, TT-263), or the first-turn intro's Got it (TT-265).
    case gotIt = "got_it"
    case back
    /// The first-turn intro went with a swipe down or a tap outside it (TT-265, D135), and the first train strip's sheet
    /// (TT-288, D157).
    case dismissed
    /// The first train strip's sheet: "Pick my train" (TT-288, D157).
    case pickMyTrain = "pick_my_train"
}

/// A link Settings opens outside the app (`settings_link_opened`'s `link`).
enum SettingsLink: String, Sendable {
    case privacy
    case scheduleData = "schedule_data"
    case iosNotifications = "ios_notifications"
    case iosLocation = "ios_location"
    /// The Lock Screen card's Turn on while Live Activities are off for the app in iOS (TT-264).
    case iosLiveActivities = "ios_live_activities"
    /// "Rate Train Times" in the foot: the App Store's write-a-review page (TT-287, D153).
    case rate
}
