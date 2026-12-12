import SwiftUI
import XCTest
@testable import TrainTimes

/// App Store preview film only (branch `claude/project-thread-35q2w5`, never merged): draws the Lock Screen card of every
/// moment a film take wrote (`-film.dumpActivity`) at 16 px a point, the sharp plate the film's macro opening needs, and at
/// 3 px a point, to line the plate up with the recording. Skipped unless `TEST_RUNNER_FILM_PLATES` names the folder.
@MainActor
final class FilmPlateTests: XCTestCase {
    func testDrawPlates() throws {
        guard let folder = ProcessInfo.processInfo.environment["FILM_PLATES"] else {
            throw XCTSkip("film plates only")
        }
        let width = Double(ProcessInfo.processInfo.environment["FILM_PLATE_WIDTH"] ?? "") ?? 372
        let url = URL(fileURLWithPath: folder)
        let names = try FileManager.default.contentsOfDirectory(atPath: folder).filter { $0.hasSuffix(".json") }.sorted()
        for name in names {
            let data = try Data(contentsOf: url.appendingPathComponent(name))
            let moment = try JSONDecoder().decode(FilmActivityMoment.self, from: data)
            let card = RideActivityLockView(attributes: moment.attributes, state: moment.state, isStale: false)
                .frame(width: width)
                .environment(\.colorScheme, .dark)
            for scale in [16.0, 3.0] {
                let renderer = ImageRenderer(content: card)
                renderer.scale = scale
                renderer.isOpaque = false
                let png = try XCTUnwrap(renderer.uiImage?.pngData())
                let base = (name as NSString).deletingPathExtension
                try png.write(to: url.appendingPathComponent("\(base)@\(Int(scale))x.png"))
            }
            print("FILM PLATE \(name) | \(moment.state.title) | \(moment.state.minutes ?? "-") | \(moment.state.label) | \(moment.state.value ?? "-")")
        }
    }
}
