# Preview 2 editor (Swift, runs on the Mac)

The cuts of the second App Store preview, drawn from the real takes in `film/takes` with AVFoundation and Core Image
(this Mac has no working ffmpeg).

- `engine.swift`: camera moves, depth of field, captions, touches, the sharp card plate for close-ups, H.264 or ProRes output.
- `cuts.swift`: the cuts (A is the one chosen). Build: `swiftc -O -swift-version 5 engine.swift cuts.swift -o cuts`.
- `tools/`: frame grabs, contact sheets, crops, plate alignment and image diffs used to check the cuts.

The card plates in `film/takes/plates/render` come from `Tests/UnitTests/Film/FilmPlateTests.swift`.
