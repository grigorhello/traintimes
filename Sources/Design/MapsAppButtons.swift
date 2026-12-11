import SwiftUI

/// The buttons of "Open directions in" (TT-276, D144), on Trip details' Directions and Settings › Maps app: one per maps
/// app on the iPhone, in `MapsApp`'s order, then Cancel. The dialog itself is iOS's.
struct MapsAppButtons: View {
    let apps: [MapsApp]
    let choose: (MapsApp) -> Void

    var body: some View {
        ForEach(apps) { app in
            // A choice ticks (`HapticMoment.mapsChosen`, played where it is kept).
            Button(feel: nil) { choose(app) } label: { Text(LocalizedStringKey(app.nameKey)) }
                .accessibilityIdentifier("maps.app.\(app.rawValue)")
        }
        Button(feel: .press, role: .cancel) {} label: { Text("button.cancel") }
    }
}
