import Foundation

/// A train shared from Trip details or the ride screen (TT-291, D160): the words iOS's share sheet sends, and the link to the
/// train's page on traintimes.ca (TT-290, D158). The link holds the train, its service day and the two stations, nothing
/// about the rider or the phone; a friend with the app opens it as that train's Trip details.
struct SharedTrain: Equatable, Sendable {
    let key: TripKey
    let originId: String
    let destinationId: String
    /// The stations as the app names them in a sentence, "Clarkson", "Union" (`StationNames.short`).
    let origin: String
    let destination: String
    /// The scheduled departure from the origin: the train's name, "the 5:13 PM" (D9).
    let departure: Date
    /// The arrival at the destination as expected now: the live time when late, else the timetable's.
    let arrival: Date
    /// Shared from the ride screen: "I’m on the 5:13 PM train."; before the ride, "I’m taking the 5:13 PM from Clarkson."
    let isRiding: Bool

    init(key: TripKey, from origin: Station, to destination: Station, departure: Date, arrival: Date, isRiding: Bool) {
        self.key = key
        originId = origin.id
        destinationId = destination.id
        self.origin = StationNames.short(origin.name)
        self.destination = StationNames.short(destination.name)
        self.departure = departure
        self.arrival = arrival
        self.isRiding = isRiding
    }

    /// The message before the link, every time from the one formatter.
    func text(_ formatter: some TimeFormatting) -> String {
        isRiding
            ? String(format: String(localized: "share.on_train"), formatter.time(departure), destination, formatter.time(arrival))
            : String(
                format: String(localized: "share.before"), formatter.time(departure), origin, destination, formatter.time(arrival)
            )
    }

    /// `https://traintimes.ca/ride/?t=<trip id>&d=<yyyymmdd>&f=<stop>&to=<stop>`, the page TT-290 serves.
    var url: URL {
        var components = URLComponents()
        components.scheme = "https"
        components.host = Self.host
        components.path = Self.path
        components.queryItems = [
            URLQueryItem(name: "t", value: key.tripId),
            URLQueryItem(name: "d", value: key.serviceDay.gtfsDate),
            URLQueryItem(name: "f", value: originId),
            URLQueryItem(name: "to", value: destinationId),
        ]
        return components.url!
    }

    static let host = "traintimes.ca"
    static let path = "/ride/"
}
