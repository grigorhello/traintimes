import SwiftUI

/// "Notifications are off" (TT-169, D58), saying it once: "3 trains can’t notify you.", with Turn on in iOS Settings. On the
/// My trains tab over the cards, and on Settings over the film since TT-262 (D134). The bell swings when the card shows;
/// the button nudges each time `nudges` grows (a bell tapped while notifications are off).
struct NotificationsOffCard: View {
    /// "3 trains can’t notify you." (`AlertsViewModel.offLine(count:)`).
    let line: String
    var nudges = 0
    let cardID: String
    let buttonID: String
    let onTurnOn: () -> Void
    @State private var shakes = 0

    var body: some View {
        SettingsCard {
            HStack(spacing: 14) {
                Image(systemName: "bell.slash.fill")
                    .font(.system(size: TTSize.iconSM))
                    .foregroundStyle(TTColor.cancelInk)
                    .settingsBellSwing(trigger: shakes)
                    .frame(width: TTSize.targetMin, height: TTSize.targetMin)
                    .background(TTColor.cancelFill, in: Circle())
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("settings.notifications.status_off").font(TTFont.headline).foregroundStyle(TTColor.ink)
                    Text(verbatim: line)
                        .font(TTFont.footnote)
                        .foregroundStyle(TTColor.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
            }
            .padding(TTSpace.s4)
            Button(feel: .press, action: onTurnOn) {
                Text("settings.notifications.turn_on_ios").frame(maxWidth: .infinity)
            }
            .buttonStyle(.ttGlassPrimary)
            .keyframeAnimator(initialValue: 1.0, trigger: nudges) { content, scale in
                content.scaleEffect(scale)
            } keyframes: { _ in
                LinearKeyframe(1.04, duration: 0.13, timingCurve: .easeOut)
                LinearKeyframe(1.0, duration: 0.25, timingCurve: .easeOut)
            }
            .padding(.horizontal, TTSpace.s4)
            .padding(.bottom, TTSpace.s4)
            .accessibilityIdentifier(buttonID)
        }
        .onAppear { shakes += 1 }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(cardID)
    }
}
