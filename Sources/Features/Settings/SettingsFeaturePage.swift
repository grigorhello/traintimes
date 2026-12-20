import SwiftUI

/// One visit to a feature's page (TT-262, D134), or to the first turn's sheet (TT-265, D135): the steps' player, what the
/// button did last, and the two events, `feature_intro_opened` when the page shows and `feature_intro_closed` when it goes.
@Observable @MainActor
final class FeatureIntroSession {
    let feature: IntroFeature
    let source: IntroSource
    var steps: IntroSteps
    /// What `feature_intro_closed` says if nothing else happens: `back` on a page, `dismissed` on the sheet.
    private(set) var outcome: IntroOutcome
    private let loops: Bool
    /// Grows each time iOS keeps the feature off, so the quiet line shakes.
    private(set) var refusals = 0
    private let now: @MainActor () -> Date
    private var openedAt: Date?
    private var closed = false

    /// `step` is where the page opens (snapshots draw each one); a visit starts at the first. The sheet's steps play once
    /// (`loops` false).
    init(
        feature: IntroFeature, source: IntroSource, step: Int = 0, loops: Bool = true, outcome: IntroOutcome = .back,
        now: @escaping @MainActor () -> Date = { Date() }
    ) {
        self.feature = feature
        self.source = source
        self.loops = loops
        self.outcome = outcome
        self.now = now
        steps = IntroSteps(step: step, landedAt: now(), plays: false, loops: loops)
    }

    /// The page landed: its steps start 300 ms later where they play (not under Reduce Motion or in snapshots), and the
    /// visit is counted once, with how many widgets are placed on Widgets' page (TT-263).
    func landed(plays: Bool, placed: Int? = nil) {
        guard openedAt == nil else { return }
        let landedAt = now()
        openedAt = landedAt
        steps = IntroSteps(step: steps.anchorStep, landedAt: landedAt, plays: plays, loops: loops)
        Analytics.track(.featureIntroOpened(feature, source: source, placed: feature == .widgets ? placed : nil))
    }

    /// The button did its work: turned on, turned off, or iOS kept the feature off.
    func record(turnedOn: Bool, refused: Bool) {
        if refused {
            refusals += 1
        } else {
            outcome = turnedOn ? .turnedOn : .turnedOff
        }
    }

    /// "Got it" on a page with nothing to turn on (Widgets, TT-263), just before the page goes, and the first turn's
    /// sheet's Got it (TT-265).
    func gotIt() {
        outcome = .gotIt
    }

    /// The first train strip's sheet: "Pick my train", just before it goes (TT-288, D157).
    func pickedMyTrain() {
        outcome = .pickMyTrain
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
        case .widgets: "settings.widgets"
        }
    }

    /// Boards 37, 35, 36 and 34.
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
        case .widgets:
            [
                IntroCaption(title: "intro.widgets.1.title", detail: "intro.widgets.1.detail"),
                IntroCaption(title: "intro.widgets.2.title", detail: "intro.widgets.2.detail"),
                IntroCaption(title: "intro.widgets.3.title", detail: "intro.widgets.3.detail"),
            ]
        }
    }

    /// The ids UI tests find a row and a film slide by: `settings.feature.nearest_station`.
    var rowID: String { "settings.feature.\(rawValue)" }
}

/// A feature's page (boards 34 to 37): the shared three-step component with the feature's scenes, its "Turn on" or "Turn
/// off" (today's switch rules, `SettingsViewModel.turn(_:on:)`), and for Ride starts by itself the "Also when the app is
/// closed" switch over the button while it is on. The Lock Screen card's page (board 36, TT-264) has its button alone.
/// Widgets (TT-263, board 34) has nothing to turn on: its badge is the placed count and its button "Got it", which closes
/// the page.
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
    /// The badge in the accent: the feature on, or a widget placed.
    private var isOn: Bool {
        feature == .widgets ? (viewModel.placedCount ?? 0) > 0 : viewModel.state(of: feature) == .on
    }

    /// "On" or "Off"; for Widgets "2 placed" or "None yet".
    private var badge: LocalizedStringKey {
        guard feature == .widgets else { return isOn ? "settings.state.on" : "settings.state.off" }
        // Already read from the strings ("%d placed" takes a number); no key reads like it, so it shows as it is.
        return LocalizedStringKey(FeatureState.placed(viewModel.placedCount ?? 0).word)
    }

    var body: some View {
        FeatureIntroPage(
            name: feature.nameKey,
            badge: badge,
            isOn: isOn,
            captions: feature.captions,
            steps: $session.steps,
            onStepByHand: { viewModel.play(.introStep) },
            onBack: { dismiss() },
            scene: { step, progress in
                switch feature {
                case .nearestStation: NearestStationScene(step: step, progress: progress, stations: viewModel.introStations)
                case .autoRide: RideStartsScene(step: step, progress: progress)
                case .lockCard: LockCardScene(step: step, progress: progress)
                case .widgets: WidgetsScene(step: step, progress: progress)
                }
            },
            trailing: { TabFeedbackEntry(tab: .settings, source: .settingsTab) },
            controls: { controls }
        )
        .onAppear { session.landed(plays: playsIntros && !reduceMotion, placed: viewModel.placedCount) }
        .onDisappear { session.close() }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("intro.\(feature.rawValue)")
    }

    @ViewBuilder
    private var controls: some View {
        if feature == .widgets {
            gotItControls
        } else {
            switchControls
        }
    }

    /// Widgets: "Got it" closes the page (Tap), over "Change what a widget shows with Edit Widget."
    private var gotItControls: some View {
        VStack(spacing: TTSpace.s3) {
            // `gotIt()` taps (`HapticMoment.introGotIt`).
            Button(feel: nil) {
                viewModel.gotIt()
                session.gotIt()
                dismiss()
            } label: {
                Text("intro.got_it")
            }
            .buttonStyle(IntroButtonStyle(isFilled: true))
            .accessibilityIdentifier("intro.button")
            IntroQuietLine(text: LocalizedStringKey(viewModel.quietLine(for: feature)))
        }
    }

    private var switchControls: some View {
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
            // `turn(_:on:)` plays Rail joint, Tap or Warning.
            Button(feel: nil) {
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
