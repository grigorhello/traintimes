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

    /// `-film.platforms YES`: Live data › On time posts a platform on every train, as Mixed and Board do.
    static var postsPlatforms: Bool {
        UserDefaults.standard.bool(forKey: "film.platforms")
    }
}
