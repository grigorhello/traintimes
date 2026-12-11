import SwiftUI

/// The Time changed card (TT-254, D129; the Alerts canvas's board 50), all a Time changed alert's sheet shows: "Time
/// changed" with its sentence, Pick a new train, and Remove from My trains in red under a hairline (TT-274, D142: the
/// switch and the day marks left with the alert card; the days live in the My train sheet).
struct TripAlertCardView: View {
    let card: TripAlertCard
    let onRemove: () -> Void
    let onPickNewTrain: () -> Void

    static let changedTopRow: CGFloat = 64
    static let removeRow: CGFloat = 46
    static let buttonHeight: CGFloat = 52

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            changedTop
            Button(feel: .press, action: onPickNewTrain) {
                Text("alerts.pick_new_train")
                    .frame(maxWidth: .infinity, minHeight: Self.buttonHeight)
            }
            .buttonStyle(.ttGlassPrimary)
            .padding(.top, 6)
            .padding(.bottom, 14)
            .accessibilityIdentifier("trip.pickNewTrain")
            removeButton
        }
        .padding(.top, 6)
        .padding(.horizontal, TTSpace.s4)
        .padding(.bottom, 6)
        .ttSheetCard()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("trip.alertCard")
    }

    private var changedTop: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: TTSpace.s2) {
                Circle()
                    .fill(TTColor.delayInk)
                    .frame(width: 10, height: 10)
                    .accessibilityHidden(true)
                Text("alerts.time_changed")
                    .font(TTFont.headline)
                    .tracking(-0.4)
                    .foregroundStyle(TTColor.delayInk)
            }
            Text(verbatim: card.changedLine)
                .font(TTFont.subhead)
                .tracking(-0.2)
                .foregroundStyle(TTColor.inkSecondary)
                .lineLimit(2)
                .minimumScaleFactor(0.85)
        }
        .frame(maxWidth: .infinity, minHeight: Self.changedTopRow, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    private var removeButton: some View {
        // Remove plays the model's Drop.
        Button(feel: nil, action: onRemove) {
            Text("trip.my_train.remove")
                .font(TTFont.badgeLarge)
                .tracking(-0.2)
                .foregroundStyle(TTColor.cancelInk)
                .frame(maxWidth: .infinity, minHeight: Self.removeRow, alignment: .leading)
                .contentShape(Rectangle())
        }
        .buttonStyle(RemovePressStyle())
        .overlay(alignment: .top) {
            Rectangle().fill(TTColor.hairline).frame(height: 1)
        }
        .accessibilityIdentifier("trip.removeAlert")
    }
}

/// Remove dims while pressed, as a link does.
private struct RemovePressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.opacity(configuration.isPressed ? 0.45 : 1)
    }
}
