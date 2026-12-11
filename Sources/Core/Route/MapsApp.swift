import Foundation
import UIKit

/// A maps app Directions can open (TT-276, D144). The raw value is the analytics name (`directions_opened`'s and
/// `maps_app_chosen`'s `app`) and what `settings.mapsApp` keeps. The order is the dialog's.
enum MapsApp: String, CaseIterable, Identifiable, Sendable {
    case apple, google, waze

    /// Where `AppSettings.mapsApp` keeps the rider's choice.
    static let key = "settings.mapsApp"

    var id: Self { self }

    /// "Apple Maps", "Google Maps", "Waze": the dialog's buttons and the Settings row's value.
    var nameKey: String { "maps.app.\(rawValue)" }

    var name: String { String(localized: String.LocalizationValue(nameKey)) }

    /// The URL scheme that says the app is on the iPhone (listed in `LSApplicationQueriesSchemes`, `Config/Info.plist`).
    /// Apple Maps has none: it is always counted, as MapKit opens it (or offers it back from the App Store).
    var scheme: String? {
        switch self {
        case .apple: nil
        case .google: "comgooglemaps"
        case .waze: "waze"
        }
    }

    /// The app Directions opens without asking: the only maps app on the iPhone, or the kept one while it is still there;
    /// nil asks ("Open directions in"). A kept app that was deleted asks again.
    static func opening(installed: [MapsApp], kept: MapsApp?) -> MapsApp? {
        if installed.count <= 1 { return installed.first ?? .apple }
        guard let kept, installed.contains(kept) else { return nil }
        return kept
    }

    /// Directions to a place in Google Maps or Waze; nil for Apple Maps, which MapKit opens. No travel mode is set, so the
    /// app uses the rider's own, as Apple Maps does (D64).
    func directionsURL(to place: GeoPoint) -> URL? {
        let point = "\(place.latitude),\(place.longitude)"
        switch self {
        case .apple: return nil
        case .google: return URL(string: "comgooglemaps://?daddr=\(point)")
        case .waze: return URL(string: "waze://?ll=\(point)&navigate=yes")
        }
    }
}

/// Which maps apps are on the iPhone (TT-276, D144), behind a protocol so tests set them. Read on each tap and each time
/// Settings shows, so an app installed or deleted meanwhile counts.
@MainActor
protocol InstalledMapsReading {
    /// In `MapsApp`'s order, Apple Maps always first.
    var apps: [MapsApp] { get }
}

@MainActor
struct SystemInstalledMaps: InstalledMapsReading {
    var apps: [MapsApp] {
        MapsApp.allCases.filter { app in
            guard let scheme = app.scheme else { return true }
            guard let url = URL(string: "\(scheme)://") else { return false }
            return UIApplication.shared.canOpenURL(url)
        }
    }
}

/// Where the rider chose a maps app (`maps_app_chosen`'s `source`).
enum MapsChoiceSource: String, Sendable {
    /// The dialog after a Directions tap.
    case directions
    /// Settings › Maps app.
    case settings
}
