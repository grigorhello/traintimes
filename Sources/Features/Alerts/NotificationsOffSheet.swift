import SwiftUI

/// The notifications-off sheet (TT-294, D157): a bell tapped while notifications are off, or after iOS kept no answer to
/// its dialog, saves nothing and says so here, once and clearly: the crossed bell, "Notifications are off", why, Turn on in
/// iOS Settings and Not now. The location ask's shape (`PermissionAsk`). Presented by Schedule and the My trains tab
/// (RootView) and by Trip details from `AlertBellModel.notificationsSheet`.
struct NotificationsOffSheet: View {
    var onTurnOn: () -> Void = {}
    var onNotNow: () -> Void = {}

    var body: some View {
        PermissionAsk(
            title: "settings.notifications.status_off", line: "notifications.sheet.line",
            action: "settings.notifications.turn_on_ios",
            actionID: "notifications.sheet.turnOn", laterID: "notifications.sheet.later",
            glyph: .notificationsOff, actionFeel: .press, onAction: onTurnOn, onLater: onNotNow
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("notifications.sheet")
    }
}

extension View {
    /// Presents `bells`' notifications-off sheet (TT-294, D157): Turn on in iOS Settings remembers the train and opens the
    /// app's page there, Not now and a swipe down close it. `source` names the surface for `notifications_sheet_answered`.
    func notificationsOffSheet(_ bells: AlertBellModel?, source: NotificationsSheetSource) -> some View {
        modifier(NotificationsOffSheetPresenter(bells: bells, source: source))
    }
}

private struct NotificationsOffSheetPresenter: ViewModifier {
    let bells: AlertBellModel?
    let source: NotificationsSheetSource
    @Environment(\.openURL) private var openURL

    func body(content: Content) -> some View {
        content.sheet(item: Binding(
            get: { bells?.notificationsSheet },
            set: { if $0 == nil { bells?.closeNotificationsSheet(.dismissed, source: source) } }
        )) { _ in
            NotificationsOffSheet(
                onTurnOn: {
                    bells?.closeNotificationsSheet(.settings, source: source)
                    openURL(AlertBellModel.notificationSettingsURL)
                },
                onNotNow: { bells?.closeNotificationsSheet(.notNow, source: source) }
            )
        }
    }
}
