import Foundation
import os

/// The writer's log (TT-185): a write that failed, or one that never finished, left no trace, and the widgets kept
/// the old file. No rider data in it: the sizes and the error's type only.
private let widgetLog = Logger(subsystem: Bundle.main.bundleIdentifier ?? "TrainTimes", category: "widgets")

/// The routes of the widgets placed on the Home and Lock Screens: `PlacedWidgetRoutes` reads their From and To from
/// WidgetKit (TT-183).
protocol WidgetRoutesProviding: Sendable {
    /// Throws when the widgets cannot be read: that write is skipped and the last file stays.
    func routes() async throws -> [Route]
}

struct NoWidgetRoutes: WidgetRoutesProviding {
    func routes() async -> [Route] { [] }
}

/// Writes the widget file into the App Group container (TT-182, D107): the open route, each widget's route and each
/// switched-on alert's route (TT-257, D131) both ways for 14 service days (or to the feed's end), the alerted trains with
/// their alerts, the Repeat alerts' usual times, the Time format and the
/// stations. It reads the real schedule and the device clock, never Settings › Testing (Demo trains, Mock time), and fixture
/// runs make none. The widgets reload only when the bytes change.
///
/// The open route is written in its morning way, which is a value of its own in `DirectionStore` (TT-234, D116): the route
/// on Schedule now turns by itself, so the way it points when the file is written says nothing about the morning.
@MainActor
final class WidgetFileWriter {
    static let days = 14

    private let repository: any ScheduleRepository
    private let stations: any StationRepository
    private let clock: any AppClock
    private let fileURL: URL
    private let widgetRoutes: any WidgetRoutesProviding
    private let routeStore: any RouteStoring
    private let rules: AlertRules
    private let settings: AppSettings
    private let recents: RecentRoutes
    /// Holds the widgets' morning way (TT-234, D116). Nil works it out from the open route and the clock at each write, as
    /// before Automatic direction.
    private let direction: DirectionStore?
    private let reload: @MainActor () -> Void
    private var running: Task<Void, Never>?
    private var writesAgain = false

    init(
        repository: any ScheduleRepository, stations: any StationRepository, clock: any AppClock = SystemClock(), fileURL: URL,
        widgetRoutes: any WidgetRoutesProviding = NoWidgetRoutes(), routeStore: any RouteStoring, rules: AlertRules,
        settings: AppSettings, recents: RecentRoutes, direction: DirectionStore? = nil,
        reload: @escaping @MainActor () -> Void
    ) {
        self.repository = repository
        self.stations = stations
        self.clock = clock
        self.fileURL = fileURL
        self.widgetRoutes = widgetRoutes
        self.routeStore = routeStore
        self.rules = rules
        self.settings = settings
        self.recents = recents
        self.direction = direction
        self.reload = reload
    }

    /// Writes the file soon: at launch, each time the app comes to the front (a widget placed or edited meanwhile gets
    /// its route), after a route, alert, Time format or timetable change and on going to the background. A call while a
    /// write runs writes once more after it.
    func update() {
        guard running == nil else {
            writesAgain = true
            return
        }
        running = Task {
            repeat {
                writesAgain = false
                await write()
            } while writesAgain
            running = nil
        }
    }

    /// Writes the file now, atomically, and reloads the widgets when its bytes changed. False when nothing changed or the
    /// schedule could not be read (the last file stays).
    @discardableResult
    func write() async -> Bool {
        widgetLog.info("Widget file: write starts")
        let data: Data
        do {
            data = try await makeFile().encoded()
        } catch {
            widgetLog.error("Widget file: not made, \(String(describing: type(of: error)), privacy: .public)")
            return false
        }
        guard (try? Data(contentsOf: fileURL)) != data else {
            widgetLog.info("Widget file: unchanged")
            return false
        }
        do {
            try FileManager.default.createDirectory(at: fileURL.deletingLastPathComponent(), withIntermediateDirectories: true)
            try data.write(to: fileURL, options: .atomic)
        } catch {
            widgetLog.error("Widget file: not saved, \(String(describing: type(of: error)), privacy: .public)")
            return false
        }
        reload()
        widgetLog.info("Widget file: written, \(data.count, privacy: .public) bytes")
        return true
    }

    /// The file as it stands now. Making it stores the morning way when the store has none for the open route's two
    /// stations (`morningWay(of:at:)`), also when the schedule then cannot be read.
    func makeFile() async throws -> WidgetFile {
        let now = clock.now
        let open = routeStore.route
        let morning = open.map { morningWay(of: $0, at: now) }
        let firstDay = ServiceDay(containing: now)
        var lastDay = firstDay.adding(days: Self.days - 1)
        if let end = try await repository.lastServiceDay(), end < lastDay { lastDay = end }
        let days = firstDay <= lastDay ? (0...firstDay.days(to: lastDay)).map { firstDay.adding(days: $0) } : []

        let placed = try await widgetRoutes.routes()
        let allStations = try await stations.stations()
        let saved = await alertRoutes(stations: allStations, today: firstDay)
        var routes: [Route] = []
        for route in [open].compactMap({ $0 }) + placed + saved where !routes.contains(where: { $0.joinsSameStations(as: route) }) {
            routes.append(route)
        }
        var timetables: [WidgetFile.Timetable] = []
        for route in routes {
            let outbound = try await departures(route, on: days)
            let inbound = try await departures(Route(from: route.to, to: route.from, line: route.line), on: days)
            timetables.append(
                WidgetFile.Timetable(
                    from: WidgetFile.Stop(route.from), to: WidgetFile.Stop(route.to),
                    line: route.line.map { WidgetFile.TrainLine(id: $0.id, name: $0.name, colorHex: $0.colorHex) },
                    outbound: outbound, inbound: inbound
                )
            )
        }

        let usualTimes = rules.rules.filter { $0.kind == .repeating && !$0.paused }.map { rule in
            WidgetFile.UsualTime(
                route: WidgetFile.RouteKey(fromId: rule.origin.id, toId: rule.destination.id),
                minutesIntoDay: ServiceDay.minutesIntoServiceDay(rule.scheduledDeparture), weekdays: rule.weekdays.sorted()
            )
        }
        var yourStationIds: [String] = []
        for id in recents.routes.flatMap({ [$0.from.id, $0.to.id] }) where !yourStationIds.contains(id) {
            yourStationIds.append(id)
        }
        return WidgetFile(
            firstDay: firstDay, lastDay: lastDay, openRoute: morning, routes: timetables, usualTimes: usualTimes,
            timeFormat: settings.timeFormat, stations: allStations.map { WidgetFile.Stop($0) }, yourStationIds: yourStationIds,
            alerts: savedDays(today: firstDay)
        )
    }

    /// Each switched-on alert's days for the large widget's days row (TT-258, D132), as the Alerts tab's card says them
    /// (`AlertsViewModel.dots(of:)` and its words): a Repeat alert's weekdays, a one-day alert's own day and "Once".
    private func savedDays(today: ServiceDay) -> [WidgetFile.SavedDays] {
        rules.rules.filter { !$0.paused && $0.isCurrent(on: today) }.map { rule in
            let once = String(localized: "alerts.days.once")
            switch rule.kind {
            case .repeating:
                return WidgetFile.SavedDays(
                    id: rule.id, weekdays: rule.weekdays.sorted(), onceDay: nil, words: AlertDays.cardWords(of: rule.weekdays) ?? once
                )
            case .thisTrip:
                return WidgetFile.SavedDays(id: rule.id, weekdays: [], onceDay: rule.trip?.serviceDay.isoWeekday, words: once)
            }
        }
    }

    /// The open route's morning way (TT-234, D116): the stored one while it names the open route's two stations, either
    /// way round, so a turn, Undo and Switch leave it. With nothing stored (an install from before the store) or a way
    /// stored for two other stations (a link put another route on Schedule), it is taken once from the open route by
    /// D107's rule, the route as it shows before 12 PM and its reverse after, and stored. With no store, that rule at
    /// each write.
    private func morningWay(of route: Route, at now: Date) -> WidgetFile.RouteKey {
        let taken = DirectionStore.morningWay(of: route, at: now)
        guard let direction else { return taken }
        if let stored = direction.morningWay, stored == taken || stored == taken.reversed { return stored }
        direction.setMorningWay(from: route, at: now)
        return taken
    }

    /// The routes of the switched-on alerts that still apply (TT-257, D131): My trains shows their trains whatever route is
    /// open, so the file carries their timetables. A station the feed no longer lists leaves its alert out.
    private func alertRoutes(stations all: [Station], today: ServiceDay) async -> [Route] {
        var routes: [Route] = []
        for rule in rules.rules where !rule.paused && rule.isCurrent(on: today) {
            guard let from = all.first(where: { $0.id == rule.origin.id }), let to = all.first(where: { $0.id == rule.destination.id }),
                  let route = try? await stations.route(from: from, to: to) else { continue }
            // The alert covers its trains on its own line (D70), so the route carries it.
            let line = route.line?.id == rule.line ? route.line : GONetwork.line(rule.line)?.line ?? route.line
            routes.append(Route(from: route.from, to: route.to, line: line))
        }
        return routes
    }

    private func departures(_ route: Route, on days: [ServiceDay]) async throws -> [WidgetFile.Departure] {
        var departures: [WidgetFile.Departure] = []
        for day in days {
            let trips = try await repository.trips(for: route, on: day)
            for trip in trips {
                // The switched-on alert behind the train (D70's one lookup): one alert is one saved train in My trains.
                let alertId = rules.alert(for: trip, on: route).flatMap { $0.paused ? nil : $0.id }
                departures.append(
                    WidgetFile.Departure(
                        tripId: trip.key.tripId, serviceDay: trip.key.serviceDay, departure: trip.scheduledDeparture,
                        arrival: trip.scheduledArrival, isExpress: trip.tags.contains(.express),
                        isAlerted: alertId != nil, alertId: alertId
                    )
                )
            }
        }
        return departures.sorted { ($0.departure, $0.tripId) < ($1.departure, $1.tripId) }
    }
}

private extension WidgetFile.Stop {
    init(_ station: Station) {
        self.init(id: station.id, name: station.name, lines: station.lines)
    }
}

private extension Route {
    /// The same two stations, either way.
    func joinsSameStations(as other: Route) -> Bool {
        isSameDirection(as: other) || (from.id == other.to.id && to.id == other.from.id)
    }
}
