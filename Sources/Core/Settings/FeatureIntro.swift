import Foundation

/// A feature Settings introduces with its own page and a slide in the film (TT-262, D134). The raw value is the analytics
/// name (`feature_intro_opened`'s `feature`); TT-263 adds Widgets and TT-264 the Lock Screen card. The code keeps the old
/// names (`auto_direction`, `auto_ride` in `setting_changed`); riders read "Nearest station first" and "Ride starts by
/// itself".
enum IntroFeature: String, CaseIterable, Hashable, Sendable {
    /// Automatic direction (TT-234, D116).
    case nearestStation = "nearest_station"
    /// Automatic ride (TT-242, TT-243, D120).
    case autoRide = "auto_ride"
}

/// What a feature's row says: "On", "Off" or "Needs your location".
enum FeatureState: Equatable, Sendable {
    case on, off, needsLocation

    var wordKey: String {
        switch self {
        case .on: "settings.state.on"
        case .off: "settings.state.off"
        case .needsLocation: "settings.state.needs_location"
        }
    }
}

/// Where a feature's page was opened from (`feature_intro_opened`'s `source`): Settings' film or row, or the sheet that
/// rises after the route first turns by itself (`first_turn`, TT-265, D135).
enum IntroSource: String, Hashable, Sendable {
    case film, row
    case firstTurn = "first_turn"
}

/// How the rider left a feature's page (`feature_intro_closed`'s `outcome`): the last thing the button did, else back.
enum IntroOutcome: String, Sendable {
    case turnedOn = "turned_on"
    case turnedOff = "turned_off"
    /// A page with nothing to turn on (Widgets, TT-263), or the first-turn intro's Got it (TT-265).
    case gotIt = "got_it"
    case back
    /// The first-turn intro went with a swipe down or a tap outside it (TT-265, D135).
    case dismissed
}

/// A link Settings opens outside the app (`settings_link_opened`'s `link`).
enum SettingsLink: String, Sendable {
    case privacy
    case scheduleData = "schedule_data"
    case iosNotifications = "ios_notifications"
    case iosLocation = "ios_location"
}
