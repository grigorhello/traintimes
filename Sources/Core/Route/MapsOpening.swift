import MapKit
import UIKit

/// Hands a trip off to a maps app (TT-188, D64; Google Maps and Waze since TT-276, D144): directions to a station, behind
/// a protocol so tests check the tap without leaving the app.
@MainActor
protocol MapsOpening {
    /// Directions to the place, named `name`, in `app`, in the travel type the rider set there. No location permission:
    /// the maps app starts from where the rider is.
    func openDirections(to name: String, at place: GeoPoint, in app: MapsApp)
}

@MainActor
struct SystemMapsOpener: MapsOpening {
    func openDirections(to name: String, at place: GeoPoint, in app: MapsApp) {
        if let url = app.directionsURL(to: place) {
            UIApplication.shared.open(url, options: [:], completionHandler: nil)
            return
        }
        let item: MKMapItem
        if #available(iOS 26, *) {
            item = MKMapItem(location: CLLocation(latitude: place.latitude, longitude: place.longitude), address: nil)
        } else {
            // Deprecated from iOS 26 only, above the iOS 17 deployment target, so it builds without a warning.
            let coordinate = CLLocationCoordinate2D(latitude: place.latitude, longitude: place.longitude)
            item = MKMapItem(placemark: MKPlacemark(coordinate: coordinate))
        }
        item.name = name
        item.openInMaps(launchOptions: [MKLaunchOptionsDirectionsModeKey: MKLaunchOptionsDirectionsModeDefault])
    }
}
