import SwiftUI

/// One visit to a feature's page (TT-262, D134): the steps' player, what the button did last, and the two events,
/// `feature_intro_opened` when the page shows and `feature_intro_closed` when it goes.
@Observable @MainActor
final class FeatureIntroSession {
    let feature: IntroFeature
    let source: IntroSource
    var steps: IntroSteps
    private(set) var outcome: IntroOutcome = .back
    /// Grows each time iOS keeps the feature off, so the quiet line shakes.
    private(set) var refusals = 0
    private let now: @MainActor () -> Date
    private var openedAt: Date?
    private var closed = false

    /// `step` is where the page opens (snapshots draw each one); a visit starts at the first.
    init(feature: IntroFeature, source: IntroSource, step: Int = 0, now: @escaping @MainActor () -> Date = { Date() }) {
        self.feature = feature
        self.source = source
        self.now = now
        steps = IntroSteps(step: step, landedAt: now(), plays: false)
    }

    /// The page landed: its steps start 300 ms later where they play (not under Reduce Motion or in snapshots), and the
    /// visit is counted once.
    func landed(plays: Bool) {
        guard openedAt == nil else { return }
        let landedAt = now()
        openedAt = landedAt
        steps = IntroSteps(step: steps.anchorStep, landedAt: landedAt, plays: plays)
        Analytics.track(.featureIntroOpened(feature, source: source))
    }

    /// The button did its work: turned on, turned off, or iOS kept the feature off.
    func record(turnedOn: Bool, refused: Bool) {
        if refused {
            refusals += 1
        } else {
            outcome = turnedOn ? .turnedOn : .turnedOff
        }
    }

    /// The page went (back, the edge swipe, another tab): `feature_intro_closed`, once.
    func close() {
        guard let openedAt, !closed else { return }
        closed = true
        let at = now()
        Analytics.track(
            .featureIntroClosed(
                feature, stepsSeen: steps.stepsSeen(at: at), byHand: steps.byHand,
                seconds: max(0, Int(at.timeIntervalSince(openedAt))), outcome: outcome
            )
        )
    }
}

extension IntroFeature {
    /// The rider's name for it, as in the row, the film and the page's title.
    var nameKey: LocalizedStringKey {
        switch self {
        case .nearestStation: "settings.auto_direction"
        case .autoRide: "settings.auto_ride"
        case .lockCard: "settings.lock_card"
        }
    }

    /// Boards 37, 35 and 36.
    var captions: [IntroCaption] {
        switch self {
        case .nearestStation:
            [
                IntroCaption(title: "intro.nearest.1.title", detail: "intro.nearest.1.detail"),
                IntroCaption(title: "intro.nearest.2.title", detail: "intro.nearest.2.detail"),
                IntroCaption(title: "intro.nearest.3.title", detail: "intro.nearest.3.detail"),
            ]
        case .autoRide:
            [
                IntroCaption(title: "intro.ride.1.title", detail: "intro.ride.1.detail"),
                IntroCaption(title: "intro.ride.2.title", detail: "intro.ride.2.detail"),
                IntroCaption(title: "intro.ride.3.title", detail: "intro.ride.3.detail"),
            ]
        case .lockCard:
            [
                IntroCaption(title: "intro.lock.1.title", detail: "intro.lock.1.detail"),
                IntroCaption(title: "intro.lock.2.title", detail: "intro.lock.2.detail"),
                IntroCaption(title: "intro.lock.3.title", detail: "intro.lock.3.detail"),
            ]
        }
    }

    /// The ids UI tests find a row and a film slide by: `settings.feature.nearest_station`.
    var rowID: String { "settings.feature.\(rawValue)" }
}

/// A feature's page (boards 34 to 37): the shared three-step component with the feature's scenes, its "Turn on" or "Turn
/// off" (today's switch rules, `SettingsViewModel.turn(_:on:)`), and for Ride starts by itself the "Also when the app is
/// closed" switch over the button while it is on. The Lock Screen card's page (board 36, TT-264) has its button alone.
struct SettingsFeaturePage: View {
    let viewModel: SettingsViewModel
    @State private var session: FeatureIntroSession
    @State private var busy = false
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.playsFeatureIntros) private var playsIntros

    init(viewModel: SettingsViewModel, session: FeatureIntroSession) {
        self.viewModel = viewModel
        _session = State(initialValue: session)
    }

    private var feature: IntroFeature { session.feature }
    private var isOn: Bool { viewModel.state(of: feature) == .on }

    var body: some View {
        FeatureIntroPage(
            name: feature.nameKey,
            badge: isOn ? "settings.state.on" : "settings.state.off",
            isOn: isOn,
            captions: feature.captions,
            steps: $session.steps,
            onStepByHand: { viewModel.play(.introStep) },
            onBack: { dismiss() },
            scene: { step, progress in
                switch feature {
                case .nearestStation: NearestStationScene(step: step, progress: progress)
                case .autoRide: RideStartsScene(step: step, progress: progress)
                case .lockCard: LockCardScene(step: step, progress: progress)
                }
            },
            trailing: { TabFeedbackEntry(tab: .settings, source: .settingsTab) },
            controls: { controls }
        )
        .onAppear { session.landed(plays: playsIntros && !reduceMotion) }
        .onDisappear { session.close() }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("intro.\(feature.rawValue)")
    }

    private var controls: some View {
        VStack(spacing: TTSpace.s3) {
            if feature == .autoRide, viewModel.showsAutoRideClosed {
                Toggle(isOn: Binding(get: { viewModel.autoRideClosed }, set: { viewModel.autoRideClosed = $0 })) {
                    Text("settings.auto_ride.closed").font(TTFont.body).foregroundStyle(TTColor.ink)
                }
                .tint(TTColor.accent)
                .padding(.horizontal, TTSpace.s1)
                .frame(minHeight: SettingsMetrics.rowHeight)
                .accessibilityIdentifier("settings.autoRideClosed")
            }
            Button {
                guard !busy else { return }
                busy = true
                let turnsOn = !isOn
                Task {
                    let refused = await viewModel.turn(feature, on: turnsOn)
                    session.record(turnedOn: turnsOn, refused: refused)
                    busy = false
                }
            } label: {
                Text(isOn ? "intro.turn_off" : "intro.turn_on")
                    .contentTransition(.opacity)
                    .animation(TTMotion.cross, value: isOn)
            }
            .buttonStyle(IntroButtonStyle(isFilled: !isOn))
            .accessibilityIdentifier("intro.button")
            IntroQuietLine(text: LocalizedStringKey(viewModel.quietLine(for: feature)), shakes: session.refusals)
        }
    }
}
