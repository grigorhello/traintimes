import SwiftUI

/// Settings' film (TT-262, D134; boards 51 to 53): one card whose upper 136 pt plays a feature's scene and whose 56 pt bar,
/// under a hairline, names it with "See how it works" (or "Not set up yet · See how"), the dots and a round arrow. It plays
/// one round when the tab shows and rests (`FilmRound`); a swipe moves it, a tap opens the page of the feature it shows.
struct SettingsFilm: View {
    static let height: CGFloat = 136
    private static let barHeight: CGFloat = 56

    let features: [IntroFeature]
    /// Nearest station first's slide plays on the rider's own stations (TT-265, D135).
    var stations: IntroStations = .sample
    /// Where the round ends: the first feature not set up, else the first.
    let resting: IntroFeature
    let state: (IntroFeature) -> FeatureState
    @Binding var round: FilmRound
    let onOpen: (IntroFeature) -> Void
    /// A swipe moved the film: Tick.
    let onSwipe: () -> Void

    /// Bumped when the film comes to rest, so the timeline is paused again.
    @State private var stillCount = 0
    /// The last moment a finger dragged across the film: the tap that ends a swipe opens nothing.
    @State private var draggedAt: Date?

    private var restingIndex: Int { features.firstIndex(of: resting) ?? 0 }

    var body: some View {
        let moving = round.motionEnds(at: Date()) > 0
        _ = stillCount
        return TimelineView(.animation(paused: !moving)) { context in
            let position = round.position(at: context.date, resting: restingIndex)
            // The page that opens taps (`HapticMoment.introOpen`).
            Button(feel: nil) {
                if let draggedAt, Date().timeIntervalSince(draggedAt) < 0.4 { return }
                onOpen(features[position.slide])
            } label: {
                VStack(spacing: 0) {
                    slides(position)
                    Rectangle().fill(TTColor.hairline).frame(height: 1)
                    bar(position)
                }
                .background(TTColor.surface)
                .clipShape(RoundedRectangle(cornerRadius: TTRadius.xl, style: .continuous))
                .contentShape(RoundedRectangle(cornerRadius: TTRadius.xl, style: .continuous))
            }
            .buttonStyle(FilmPressStyle())
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("settings.film")
            .accessibilityValue(Text(verbatim: features[position.slide].rawValue))
        }
        .ttSheetCard()
        .simultaneousGesture(
            DragGesture(minimumDistance: 20)
                .onChanged { _ in draggedAt = Date() }
                .onEnded { drag in
                    let dx = drag.translation.width
                    guard abs(dx) > 40, abs(dx) > abs(drag.translation.height) else { return }
                    if round.swipe(by: dx < 0 ? 1 : -1, at: Date(), resting: restingIndex) { onSwipe() }
                }
        )
        .task(id: round) {
            let wait = round.motionEnds(at: Date())
            guard wait > 0 else { return }
            try? await Task.sleep(for: .seconds(wait))
            stillCount += 1
        }
    }

    /// The slides cross-fade on `TTMotion.cross`; a swipe slides the new one in from its side.
    private func slides(_ position: FilmRound.Position) -> some View {
        ZStack {
            if let previous = position.previous {
                slide(previous, progress: 1, offset: position.direction == 0 ? 0 : -Double(position.direction) * position.fadeIn)
                    .opacity(position.direction == 0 ? 1 - min(1, position.fadeIn) : 1)
            }
            slide(
                position.slide, progress: position.progress,
                offset: position.previous == nil || position.direction == 0 ? 0 : Double(position.direction) * (1 - position.fadeIn)
            )
            .opacity(position.previous == nil || position.direction != 0 ? 1 : min(1, position.fadeIn))
        }
        .frame(height: Self.height)
        .clipped()
    }

    /// `offset` in widths of the film: 1 is a whole width to the right.
    private func slide(_ index: Int, progress: Double, offset: Double) -> some View {
        FilmSlide(feature: features[index], progress: progress, stations: stations)
            .visualEffect { content, proxy in content.offset(x: proxy.size.width * offset) }
    }

    private func bar(_ position: FilmRound.Position) -> some View {
        HStack(spacing: TTSpace.s3) {
            ZStack(alignment: .leading) {
                if let previous = position.previous {
                    caption(features[previous]).opacity(1 - min(1, position.fadeIn))
                }
                caption(features[position.slide]).opacity(position.previous == nil ? 1 : min(1, position.fadeIn))
            }
            Spacer(minLength: TTSpace.s2)
            HStack(spacing: 5) {
                ForEach(features.indices, id: \.self) { index in
                    Circle()
                        .fill(dotLit(index, position) > 0.5 ? TTColor.accent : TTColor.inkTertiary.opacity(0.45))
                        .frame(width: 6, height: 6)
                }
            }
            .accessibilityHidden(true)
            Image(systemName: "chevron.right")
                .font(TTFont.badge)
                .foregroundStyle(TTColor.onAccent)
                .frame(width: 32, height: 32)
                .background(TTColor.accent, in: Circle())
                .accessibilityHidden(true)
        }
        .padding(.horizontal, TTSpace.s4)
        .frame(height: Self.barHeight)
    }

    /// The dot of the slide showing is lit; during a cross-fade the new one lights halfway.
    private func dotLit(_ index: Int, _ position: FilmRound.Position) -> Double {
        if index == position.slide { return position.previous == nil ? 1 : position.fadeIn }
        if index == position.previous { return 1 - position.fadeIn }
        return 0
    }

    private func caption(_ feature: IntroFeature) -> some View {
        let notSetUp = !state(feature).isSetUp
        return VStack(alignment: .leading, spacing: 1) {
            Text(feature.nameKey)
                .font(TTFont.filmName)
                .foregroundStyle(TTColor.ink)
                .lineLimit(1)
            Text(notSetUp ? "settings.film.not_set_up" : "settings.film.see_how")
                .font(TTFont.badge)
                .foregroundStyle(notSetUp ? TTColor.delayInk : TTColor.accent)
                .lineLimit(1)
        }
    }
}

/// The film's press: 0.98, as a train card's.
private struct FilmPressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.98 : 1)
            .animation(TTMotion.press, value: configuration.isPressed)
    }
}
