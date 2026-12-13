import Foundation

/// App Store preview film only (branch `claude/project-thread-35q2w5`, never merged): launch arguments that move the demo
/// train onto a real train's times, so one train runs through every shot of the film. With none of them set the demos play
/// as they always do.
enum FilmStaging {
    /// `-film.demoMinutes "5,12,20,27,34,41"`: the demo train's six calls (Union, Exhibition, Mimico, Long Branch, Port
    /// Credit, Clarkson) in minutes after 5:00 PM.
    static var minutes: [Int]? {
        guard let raw = UserDefaults.standard.string(forKey: "film.demoMinutes") else { return nil }
        let values = raw.split(separator: ",").compactMap { Int($0.trimmingCharacters(in: .whitespaces)) }
        return values.count == 6 ? values : nil
    }

    /// `-film.demoPlatform 4`: the departure demo's platform.
    static var platform: String? {
        UserDefaults.standard.string(forKey: "film.demoPlatform")
    }

    /// `-film.demoDelay 0`: how late the departure demo's train runs, in minutes.
    static var delay: Int? {
        UserDefaults.standard.string(forKey: "film.demoDelay").flatMap { Int($0) }
    }

    /// `-film.demoLead 200`: the departure demo's clock starts this many seconds before the train's scheduled time.
    static var lead: Int? {
        UserDefaults.standard.string(forKey: "film.demoLead").flatMap { Int($0) }
    }

    /// `-film.hideTesting YES`: Settings leaves out its Testing row, which the App Store build does not have.
    static var hidesTesting: Bool {
        UserDefaults.standard.bool(forKey: "film.hideTesting")
    }

    /// `-film.noNotices YES`: no line notices, the real feed's included (App Store screenshots of the plain schedule).
    static var hidesNotices: Bool {
        UserDefaults.standard.bool(forKey: "film.noNotices")
    }

    /// `-film.platforms YES`: Live data › On time posts a platform on every train, as Mixed and Board do.
    static var postsPlatforms: Bool {
        UserDefaults.standard.bool(forKey: "film.platforms")
    }

    /// With `-film.platforms`: the platform each train shows. Trains from Union get the pairs Union posts (D122) and the
    /// story train (from Union at the first of `-film.demoMinutes` after 5:00 PM) gets `-film.demoPlatform`, so the
    /// Schedule card, Trip details and the Lock Screen card show the same platform; other stations get 2 and 3 in turn.
    static func platforms(_ trips: [Trip], from stationId: String) -> [Trip] {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "America/Toronto") ?? .current
        let pairs = ["9/10", "11/12", "5/6", "3/4"]
        return trips.sorted { $0.scheduledDeparture < $1.scheduledDeparture }.enumerated().map { index, trip in
            var trip = trip
            let time = calendar.dateComponents([.hour, .minute], from: trip.scheduledDeparture)
            if stationId == "UN", let story = minutes?.first, let platform, time.hour == 17, time.minute == story {
                trip.platform = .published(platform)
            } else if stationId == "UN" {
                trip.platform = .published(pairs[index % pairs.count])
            } else {
                trip.platform = .published(String(2 + index % 2))
            }
            return trip
        }
    }

    /// `-film.dumpActivity <folder on the Mac>`: every Live Activity the app starts or updates is also written there as JSON
    /// (its attributes and state, one file a moment), so the film can draw the same card again at a higher scale
    /// (`Tests/UnitTests/Film/FilmPlateTests.swift`).
    nonisolated static func dump(_ attributes: RideActivityAttributes, _ state: RideActivityAttributes.ContentState) {
        guard let folder = UserDefaults.standard.string(forKey: "film.dumpActivity") else { return }
        let name = String(format: "activity-%.0f.json", Date().timeIntervalSince1970 * 1000)
        let moment = FilmActivityMoment(attributes: attributes, state: state)
        try? JSONEncoder().encode(moment).write(to: URL(fileURLWithPath: folder).appendingPathComponent(name))
    }
}

/// One moment of a Live Activity, as `FilmStaging.dump` writes it.
struct FilmActivityMoment: Codable, Sendable {
    let attributes: RideActivityAttributes
    let state: RideActivityAttributes.ContentState
}
