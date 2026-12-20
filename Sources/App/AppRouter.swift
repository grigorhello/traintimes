import Foundation
import Observation

enum AppTab: Hashable {
    case schedule, alerts, settings
}

/// Everything that opens as a native `.sheet`, so the timetable is always one dismiss away.
enum AppSheet: String, Identifiable {
    case tripDetails, lineNotices
    var id: String { rawValue }
}

/// App-wide navigation state: selected tab, the one presented sheet and the Alerts tab dot.
@Observable @MainActor
final class AppRouter {
    var selectedTab: AppTab = .schedule
    var presentedSheet: AppSheet?
    /// Accent dot on the Alerts tab icon (TT-143 sets it); never a number.
    var showsAlertsDot = false
    /// A tapped notification RootView has not opened yet (TT-144). A tap that launches the app arrives before the view.
    var pendingLink: NotificationLink?
    /// Where the pending link came from: a notification, or a `traintimes://` link (a widget, TT-182).
    private(set) var pendingLinkSource: TripOpenSource = .notification

    /// The Settings tab (D48).
    func openSettings() {
        selectedTab = .settings
    }

    func present(_ sheet: AppSheet) {
        presentedSheet = sheet
    }

    func dismissSheet() {
        presentedSheet = nil
    }

    /// A shared train's traintimes.ca link (TT-291, D160) RootView has not opened yet: UI tests pass one in the launch
    /// environment (`TT_LINK`, Debug only), as a stand-in for the tap in Messages that opened the app.
    var pendingSharedTrain: URL?

    /// The pending link came from Yes on the departure question's notification (TT-231): its ride starts too.
    var pendingLinkBoards = false

    /// A notification tap, or a widget's link; RootView opens it once it is on screen. `boards`: Yes on the departure
    /// question.
    func open(_ link: NotificationLink, source: TripOpenSource = .notification, boards: Bool = false) {
        pendingLinkSource = source
        pendingLinkBoards = boards
        pendingLink = link
    }

    /// The Alerts tab with nothing over it: a past trip's notification, or a rule that needs review (TT-144).
    func showAlerts() {
        presentedSheet = nil
        selectedTab = .alerts
    }

    /// The Schedule timeline, for a trip opened from a notification or the Alerts tab's "Add alert".
    func showSchedule() {
        selectedTab = .schedule
    }
}
