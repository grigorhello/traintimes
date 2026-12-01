import AppIntents
import Foundation
import WidgetKit

/// One widget on the Home Screen, in StandBy or on the Lock Screen (TT-183, TT-184): which one, its own route when
/// Edit widget shows A route with a From and a To, and its Show (TT-257, D131). On medium and large (TT-258, D132):
/// Another route's stations as `second`, and whether it shows two routes at all (the way back too).
struct PlacedWidget: Equatable, Sendable {
    let kind: WidgetKind
    let route: WidgetFile.RouteKey?
    var mode: WidgetMode = .myTrains
    var second: WidgetFile.RouteKey? = nil
    var showsTwoRoutes = false
}

extension WidgetKind {
    /// A placed widget by its WidgetKit kind and family: Next train's Lock Screen sizes go by their own names (TT-184), and
    /// Departures' large size too (TT-258).
    init?(kind: String, family: WidgetFamily) {
        guard let widget = WidgetKind(kind: kind) else { return nil }
        switch (widget, family) {
        case (.nextTrain, .accessoryRectangular): self = .lockRectangular
        case (.nextTrain, .accessoryCircular): self = .lockCircular
        case (.nextTrain, .accessoryInline): self = .lockInline
        case (.departures, .systemLarge): self = .large
        default: self = widget
        }
    }
}

/// The widgets the rider has placed; nil when they could not be read, which is not the same as none. Tests pass a fake;
/// the app asks WidgetKit.
protocol PlacedWidgetsProviding: Sendable {
    func widgets() async -> [PlacedWidget]?
}

/// WidgetKit's list of the placed widgets with their Edit widget settings (`TrainWidgetIntent`).
struct SystemPlacedWidgets: PlacedWidgetsProviding {
    func widgets() async -> [PlacedWidget]? {
        await withCheckedContinuation { continuation in
            WidgetCenter.shared.getCurrentConfigurations { result in
                let placed = (try? result.get())?.compactMap { info -> PlacedWidget? in
                    guard let kind = WidgetKind(kind: info.kind, family: info.family) else { return nil }
                    let intent = info.widgetConfigurationIntent(of: TrainWidgetIntent.self)
                    // Only medium and large draw a second route; the provider asks the same.
                    let second = info.family == .systemMedium || info.family == .systemLarge ? intent?.second : nil
                    var other: WidgetFile.RouteKey?
                    if case .route(let key) = second { other = key }
                    return PlacedWidget(
                        kind: kind, route: intent?.route, mode: intent?.mode ?? .myTrains, second: other, showsTwoRoutes: second != nil
                    )
                }
                continuation.resume(returning: placed)
            }
        }
    }
}

/// No widget placed: previews, the unit test host and UI tests, whose simulator may hold widgets from another run (TT-263).
struct NoPlacedWidgets: PlacedWidgetsProviding {
    func widgets() async -> [PlacedWidget]? { [] }
}

/// The placed widgets' routes for the widget file (TT-182's `WidgetRoutesProviding`): each widget's From and To as the
/// feed's stations, so the file carries their timetables. A widget whose route is not in the file yet shows "Open Train
/// Times once" until the app next writes the file (at launch and each time it comes to the front). When the widgets
/// cannot be read it throws, and the writer keeps the last file rather than drop their routes.
struct PlacedWidgetRoutes: WidgetRoutesProviding {
    struct Unreadable: Error {}

    let widgets: any PlacedWidgetsProviding
    let stations: any StationRepository

    func routes() async throws -> [Route] {
        guard let placed = await widgets.widgets() else { throw Unreadable() }
        // Another route's stations too (D132), so its timetable is in the file; the way back is in its route's already.
        let keys = placed.flatMap { [$0.route, $0.second].compactMap { $0 } }
        guard !keys.isEmpty else { return [] }
        let all = try await stations.stations()
        var routes: [Route] = []
        for key in keys {
            guard let from = all.first(where: { $0.id == key.fromId }), let to = all.first(where: { $0.id == key.toId }),
                  let route = try? await stations.route(from: from, to: to) else { continue }
            routes.append(route)
        }
        return routes
    }
}
