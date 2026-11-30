import Foundation

/// A feature Settings introduces with its own page and a slide in the film (TT-262, D134). The raw value is the analytics
/// name (`feature_intro_opened`'s `feature`); TT-263 adds Widgets, and TT-264 added the Lock Screen card. The code keeps the old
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
}

/// What a feature's row says: "On", "Off", "Needs your location" or, for the Lock Screen card, "Off in iOS Settings".
enum FeatureState: Equatable, Sendable {
    case on, off, needsLocation
    /// Live Activities are turned off for the app in iOS Settings (TT-264).
    case offInIOS

    var wordKey: String {
        switch self {
        case .on: "settings.state.on"
        case .off: "settings.state.off"
        case .needsLocation: "settings.state.needs_location"
        case .offInIOS: "settings.state.off_in_ios"
        }
    }
}

/// Where a feature's page was opened from (`feature_intro_opened`'s `source`).
enum IntroSource: String, Hashable, Sendable {
    case film, row
}

/// How the rider left a feature's page (`feature_intro_closed`'s `outcome`): the last thing the button did, else back.
enum IntroOutcome: String, Sendable {
    case turnedOn = "turned_on"
    case turnedOff = "turned_off"
    /// A page with nothing to turn on (Widgets, TT-263).
    case gotIt = "got_it"
    case back
}

/// A link Settings opens outside the app (`settings_link_opened`'s `link`).
enum SettingsLink: String, Sendable {
    case privacy
    case scheduleData = "schedule_data"
    case iosNotifications = "ios_notifications"
    case iosLocation = "ios_location"
    /// The Lock Screen card's Turn on while Live Activities are off for the app in iOS (TT-264).
    case iosLiveActivities = "ios_live_activities"
}
