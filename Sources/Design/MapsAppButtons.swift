import SwiftUI

/// The buttons of "Open directions in" (TT-276, D144), on Trip details' Directions and Settings › Maps app: one per maps
/// app on the iPhone, in `MapsApp`'s order, then Cancel. The dialog itself is iOS's.
struct MapsAppButtons: View {
    let apps: [MapsApp]
    let choose: (MapsApp) -> Void

    var body: some View {
        ForEach(apps) { app in
            Button(LocalizedStringKey(app.nameKey)) { choose(app) }
                .accessibilityIdentifier("maps.app.\(app.rawValue)")
        }
        Button("button.cancel", role: .cancel) {}
    }
}
