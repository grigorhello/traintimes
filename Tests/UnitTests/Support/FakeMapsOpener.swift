@testable import TrainTimes

/// Records the Directions taps instead of opening a maps app (TT-188; the app since TT-276).
@MainActor
final class FakeMapsOpener: MapsOpening {
    struct Opened: Equatable {
        let name: String
        let place: GeoPoint
        var app: MapsApp = .apple
    }

    private(set) var opened: [Opened] = []

    func openDirections(to name: String, at place: GeoPoint, in app: MapsApp) {
        opened.append(Opened(name: name, place: place, app: app))
    }
}

/// The maps apps on the iPhone, set by the test (TT-276); Apple Maps alone unless told.
@MainActor
final class FakeInstalledMaps: InstalledMapsReading {
    var apps: [MapsApp]

    init(_ apps: [MapsApp] = [.apple]) {
        self.apps = apps
    }
}
