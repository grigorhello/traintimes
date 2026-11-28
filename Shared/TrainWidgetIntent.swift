import AppIntents
import Foundation
import WidgetKit

/// Edit widget (TT-183, D101; TT-257, D131, board "Commute first" 8): Show, My trains or A route, and for A route From, To
/// and "Turn around at 12 PM"; one intent for Next train, Departures and the Lock Screen sizes. On medium and large, A route
/// adds Also show (TT-258, D132, board "Commute first" 8): the way back, another route or nothing, and Turn around only with
/// nothing. In `Shared/` so the app reads each placed widget's choice from WidgetKit (`SystemPlacedWidgets`).
struct TrainWidgetIntent: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "widget.edit.title"
    static var description: IntentDescription { IntentDescription("widget.edit.description") }
    /// Edit widget only: not an action in Shortcuts or Spotlight.
    static let isDiscoverable = false

    /// My trains for every widget, a placed one never edited included (iOS stores no optional default, D131); A route
    /// brings back From and To.
    @Parameter(title: "widget.edit.show", default: .myTrains)
    var show: WidgetShow

    @Parameter(title: "widget.edit.from")
    var from: StationEntity?

    @Parameter(title: "widget.edit.to")
    var to: StationEntity?

    @Parameter(title: "widget.edit.turn_around", description: "widget.edit.turn_around.description", default: true)
    var turnsAround: Bool

    /// Medium and large only: the second route under A route's (D132), the way back for a widget never edited.
    @Parameter(title: "widget.edit.also_show", default: .wayBack)
    var alsoShow: WidgetAlsoShow

    @Parameter(title: "widget.edit.also_from")
    var alsoFrom: StationEntity?

    @Parameter(title: "widget.edit.also_to")
    var alsoTo: StationEntity?

    init() {}

    /// From, To and Turn around only under A route; on medium and large Also show after To, its stations under Another
    /// route, and Turn around only with Nothing (two routes already show both ways). Small and the Lock Screen keep one
    /// route.
    static var parameterSummary: some ParameterSummary {
        When(widgetFamily: .equalTo, .systemMedium) {
            When(\.$show, .equalTo, .route) {
                When(\.$alsoShow, .equalTo, .anotherRoute) {
                    Summary {
                        \.$show
                        \.$from
                        \.$to
                        \.$alsoShow
                        \.$alsoFrom
                        \.$alsoTo
                    }
                } otherwise: {
                    When(\.$alsoShow, .equalTo, .nothing) {
                        Summary {
                            \.$show
                            \.$from
                            \.$to
                            \.$alsoShow
                            \.$turnsAround
                        }
                    } otherwise: {
                        Summary {
                            \.$show
                            \.$from
                            \.$to
                            \.$alsoShow
                        }
                    }
                }
            } otherwise: {
                Summary {
                    \.$show
                }
            }
        } otherwise: {
            When(widgetFamily: .equalTo, .systemLarge) {
                When(\.$show, .equalTo, .route) {
                    When(\.$alsoShow, .equalTo, .anotherRoute) {
                        Summary {
                            \.$show
                            \.$from
                            \.$to
                            \.$alsoShow
                            \.$alsoFrom
                            \.$alsoTo
                        }
                    } otherwise: {
                        When(\.$alsoShow, .equalTo, .nothing) {
                            Summary {
                                \.$show
                                \.$from
                                \.$to
                                \.$alsoShow
                                \.$turnsAround
                            }
                        } otherwise: {
                            Summary {
                                \.$show
                                \.$from
                                \.$to
                                \.$alsoShow
                            }
                        }
                    }
                } otherwise: {
                    Summary {
                        \.$show
                    }
                }
            } otherwise: {
                When(\.$show, .equalTo, .route) {
                    Summary {
                        \.$show
                        \.$from
                        \.$to
                        \.$turnsAround
                    }
                } otherwise: {
                    Summary {
                        \.$show
                    }
                }
            }
        }
    }

    var mode: WidgetMode { show.mode }

    /// A route's own stations; with no From or no To it follows the route open in the app, as My trains does with no saved
    /// train.
    var route: WidgetFile.RouteKey? {
        guard show == .route, let from, let to, from.id != to.id else { return nil }
        return WidgetFile.RouteKey(fromId: from.id, toId: to.id)
    }

    /// A route's second route on medium and large (D132): the way back, or Another route once both its stations are set and
    /// differ (until then one route, as Nothing). Nil under My trains. The provider asks only for those two sizes.
    var second: WidgetSecondRoute? {
        guard show == .route else { return nil }
        switch alsoShow {
        case .wayBack:
            return .wayBack
        case .anotherRoute:
            guard let alsoFrom, let alsoTo, alsoFrom.id != alsoTo.id else { return nil }
            return .route(WidgetFile.RouteKey(fromId: alsoFrom.id, toId: alsoTo.id))
        case .nothing:
            return nil
        }
    }
}

/// Edit widget's Also show (D132).
enum WidgetAlsoShow: String, AppEnum, CaseIterable {
    case wayBack = "way_back"
    case anotherRoute = "another_route"
    case nothing

    static var typeDisplayRepresentation: TypeDisplayRepresentation { TypeDisplayRepresentation(name: "widget.edit.also_show") }

    static var caseDisplayRepresentations: [WidgetAlsoShow: DisplayRepresentation] {
        [
            .wayBack: DisplayRepresentation(title: "widget.edit.also.way_back"),
            .anotherRoute: DisplayRepresentation(title: "widget.edit.also.another"),
            .nothing: DisplayRepresentation(title: "widget.edit.also.nothing"),
        ]
    }
}

/// Edit widget's Show.
enum WidgetShow: String, AppEnum, CaseIterable {
    case myTrains = "my_trains"
    case route

    static var typeDisplayRepresentation: TypeDisplayRepresentation { TypeDisplayRepresentation(name: "widget.edit.show") }

    static var caseDisplayRepresentations: [WidgetShow: DisplayRepresentation] {
        [.myTrains: DisplayRepresentation(title: "widget.edit.my_trains"), .route: DisplayRepresentation(title: "widget.edit.a_route")]
    }

    var mode: WidgetMode {
        switch self {
        case .myTrains: .myTrains
        case .route: .route
        }
    }
}

/// A station in Edit widget: its GTFS stop id and its full name, from the widget file's station list.
struct StationEntity: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "widget.edit.station"
    static let defaultQuery = StationQuery()

    let id: String
    let name: String

    init(_ stop: WidgetFile.Stop) {
        id = stop.id
        name = stop.name
    }

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)")
    }
}

/// The stations Edit widget offers: Your stations first, then every station, searched like the app's station picker (a
/// word prefix, case and accent insensitive, D54). A stored id resolves to its station.
struct StationQuery: EntityStringQuery {
    func entities(for identifiers: [String]) async throws -> [StationEntity] {
        WidgetStations.current.stops(for: identifiers).map(StationEntity.init)
    }

    func entities(matching string: String) async throws -> [StationEntity] {
        WidgetStations.current.matching(string).map(StationEntity.init)
    }

    func suggestedEntities() async throws -> [StationEntity] {
        WidgetStations.current.suggested.map(StationEntity.init)
    }
}

/// The station lists behind Edit widget, from the widget file (TT-182), apart from App Intents so they are unit tested.
struct WidgetStations: Sendable {
    let file: WidgetFile?

    /// The file in the App Group container, as it is now.
    static var current: WidgetStations {
        WidgetStations(file: WidgetFile.containerFileURL.flatMap { WidgetFile.read(from: $0) })
    }

    /// Your stations (the recent routes' stations, newest first), then the rest as the file lists them.
    var suggested: [WidgetFile.Stop] {
        guard let file else { return [] }
        let yours = file.yourStationIds.compactMap { id in file.stations.first { $0.id == id } }
        return yours + file.stations.filter { !file.yourStationIds.contains($0.id) }
    }

    /// The suggested stations whose name, or a word of it, starts with the typed text; all of them with nothing typed.
    func matching(_ text: String) -> [WidgetFile.Stop] {
        let text = text.trimmingCharacters(in: .whitespaces)
        return text.isEmpty ? suggested : suggested.filter { StationNames.matches($0.name, prefix: text) }
    }

    /// The stations with these ids, in the ids' order; an id the file does not list is left out.
    func stops(for ids: [String]) -> [WidgetFile.Stop] {
        guard let file else { return [] }
        return ids.compactMap { id in file.stations.first { $0.id == id } }
    }
}
