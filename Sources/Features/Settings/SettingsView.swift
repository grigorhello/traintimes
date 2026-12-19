import SwiftUI

/// The pages Settings pushes (TT-168, D57; TT-262, D134).
enum SettingsPage: Hashable {
    /// A feature's three-step page, from the film or its row.
    case feature(IntroFeature, IntroSource)
    case testing
    /// Settings › Testing › Haptics (TT-214).
    case haptics
}

/// Settings, the third tab (TT-105, TT-168, redesigned in TT-262, D134; boards 51 to 53 of the Settings canvas): the title,
/// the film, the features' rows, Notifications and Send feedback, and the foot, with no section headers and no paragraphs;
/// the Testing row under the foot in TestFlight and Debug builds only. Times follow the iPhone's 12 or 24-hour setting and
/// the app the iOS appearance (D84). Nothing here is needed to use the timetable; no login, payment or advertising (D5);
/// the foot's Rate Train Times opens the App Store's review page (TT-287, D153).
struct SettingsView: View {
    @State private var viewModel: SettingsViewModel
    @State private var path: [SettingsPage] = []
    @State private var film = FilmRound(count: IntroFeature.allCases.count, arrivedAt: .distantPast, plays: false)
    @State private var appeared = false
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.visibleTab) private var visibleTab
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.playsFeatureIntros) private var playsIntros

    init(viewModel: SettingsViewModel) {
        _viewModel = State(initialValue: viewModel)
    }

    var body: some View {
        NavigationStack(path: $path) {
            SettingsMainPage(viewModel: viewModel, film: $film, open: open)
                .navigationDestination(for: SettingsPage.self) { page in
                    switch page {
                    case let .feature(feature, source):
                        SettingsFeaturePage(viewModel: viewModel, session: FeatureIntroSession(feature: feature, source: source))
                    case .testing: SettingsTestingPage(viewModel: viewModel, openHaptics: { path.append(SettingsPage.haptics) })
                    case .haptics: SettingsHapticsPage()
                    }
                }
                .onAppear {
                    guard !appeared else { return }
                    appeared = true
                    arrive()
                }
        }
        // Reads the permissions when Settings appears and again each time the app returns to the foreground, also from the
        // iOS Settings app while a feature's page is open (TT-234), and how many widgets are placed (TT-263).
        .task(id: scenePhase) {
            guard scenePhase == .active else { return }
            await viewModel.refreshPermission()
            await viewModel.refreshPlacedWidgets()
            viewModel.refreshMaps()
        }
        // The film plays one round each time the tab shows; back from a feature's page it rests on that feature.
        .onChange(of: visibleTab) { _, tab in
            if tab == .settings, path.isEmpty { arrive() }
        }
        .onChange(of: path) { old, new in
            if new.isEmpty, case let .feature(feature, _)? = old.first, let index = viewModel.features.firstIndex(of: feature) {
                film.hold(index)
            }
        }
    }

    private func arrive() {
        film.arrive(at: Date(), plays: playsIntros && !reduceMotion)
    }

    private func open(_ page: SettingsPage) {
        if case .feature = page { viewModel.play(.introOpen) }
        path.append(page)
    }
}

/// The main view (boards 51 to 53): the "Notifications are off" card when alerts cannot reach the rider, the film, the
/// features' rows, Notifications and Send feedback, the foot, and Testing under it in test builds.
struct SettingsMainPage: View {
    let viewModel: SettingsViewModel
    @Binding var film: FilmRound
    let open: (SettingsPage) -> Void
    @State private var showsFeedback = false
    @Environment(\.feedbackSender) private var feedbackSender
    @Environment(\.feedbackNudge) private var feedbackNudge

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .center, spacing: TTSpace.s2) {
                    Text("nav.settings")
                        .font(TTFont.largeTitle)
                        .foregroundStyle(TTColor.ink)
                        .accessibilityAddTraits(.isHeader)
                        .accessibilityIdentifier("settings.title")
                    Spacer(minLength: 0)
                    // The Feedback button on every tab (TT-252, D128).
                    TabFeedbackEntry(tab: .settings, source: .settingsTab, isBusy: showsFeedback)
                }
                .padding(.bottom, TTSpace.s1)
                .frame(height: 52, alignment: .bottom)
                .padding(.bottom, TTSpace.s3)

                if viewModel.warnsNotificationsOff {
                    NotificationsOffCard(
                        line: AlertsViewModel.offLine(count: viewModel.switchedOnCount),
                        cardID: "settings.notificationsOff", buttonID: "settings.turnOnInSettings",
                        onTurnOn: { viewModel.open(.iosNotifications) }
                    )
                    .padding(.bottom, 18)
                }

                SettingsFilm(
                    features: viewModel.features,
                    stations: viewModel.introStations,
                    resting: viewModel.restingFeature,
                    state: { viewModel.state(of: $0) },
                    round: $film,
                    onOpen: { open(.feature($0, .film)) },
                    onSwipe: { viewModel.play(.filmSwipe) }
                )

                SettingsCard {
                    ForEach(Array(viewModel.features.enumerated()), id: \.element) { index, feature in
                        if index > 0 { SettingsHairline() }
                        featureRow(feature)
                    }
                }
                .padding(.top, 18)

                SettingsCard {
                    notificationsRow
                    if viewModel.showsMapsApp {
                        SettingsHairline()
                        mapsAppRow
                    }
                    SettingsHairline()
                    feedbackRow
                }
                .padding(.top, TTSpace.s3)

                foot.padding(.top, 22)

                if viewModel.showsTesting {
                    testingRow.padding(.top, 18)
                }
            }
            .padding(.horizontal, TTSpace.s5)
            .padding(.bottom, TTSpace.s6)
        }
        .background(TTColor.canvas)
        .toolbar(.hidden, for: .navigationBar)
        .sheet(isPresented: $showsFeedback) { FeedbackSheet(viewModel: FeedbackViewModel(sender: feedbackSender)) }
    }

    // MARK: Rows

    /// A feature's name, its state ("On", "Off", "Needs your location"; Widgets "2 placed", "None yet") cross-fading when
    /// it changes, and the chevron.
    private func featureRow(_ feature: IntroFeature) -> some View {
        let state = viewModel.state(of: feature)
        // `open` taps as a feature's page opens (`HapticMoment.introOpen`).
        return Button(feel: nil) { open(.feature(feature, .row)) } label: {
            SettingsRow(title: feature.nameKey) {
                SettingsValue(text: Text(verbatim: state.word))
                    .contentTransition(.opacity)
                    .animation(TTMotion.cross, value: state)
                SettingsChevron()
            }
        }
        .buttonStyle(SettingsRowButtonStyle(presses: true))
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier(feature.rowID)
    }

    /// A dot and a word: green On, red Off, grey Off (never asked); empty until the permission is read. A tap asks iOS
    /// while the app never has, and otherwise opens the app's page in iOS Settings.
    private var notificationsRow: some View {
        Button(feel: .press) { Task { await viewModel.notificationsTapped() } } label: {
            SettingsRow(title: "settings.notifications") {
                HStack(spacing: 6) {
                    if let dot = viewModel.notificationDot {
                        Circle()
                            .fill(dot.color)
                            .frame(width: 8, height: 8)
                            .settingsPop(trigger: viewModel.permission, from: 0.2)
                    }
                    if let word = viewModel.notificationWord {
                        SettingsValue(text: Text(verbatim: word))
                    }
                }
                SettingsExternalArrow()
            }
        }
        .buttonStyle(SettingsRowButtonStyle())
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("settings.notifications")
    }

    /// The maps app Directions opens (TT-276, D144; Trip details canvas board 12): its name, or "Not chosen". A tap asks
    /// "Open directions in" again.
    private var mapsAppRow: some View {
        Button(feel: .press) { viewModel.mapsAppTapped() } label: {
            SettingsRow(title: "settings.maps_app") {
                SettingsValue(text: Text(verbatim: viewModel.mapsAppValue))
                    .contentTransition(.opacity)
                    .animation(TTMotion.cross, value: viewModel.mapsAppValue)
                SettingsChevron()
            }
        }
        .buttonStyle(SettingsRowButtonStyle())
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("settings.mapsApp")
        .confirmationDialog(
            Text("maps.question.title"),
            isPresented: Binding(get: { viewModel.asksMaps }, set: { viewModel.asksMaps = $0 }),
            titleVisibility: .visible
        ) {
            MapsAppButtons(apps: viewModel.mapsApps) { viewModel.chooseMaps($0) }
        }
    }

    /// The feedback sheet (TT-202, D85); its "Email us instead" is the way to mail.
    private var feedbackRow: some View {
        Button(feel: .press) {
            feedbackNudge?.sheetOpened(from: .settings)
            showsFeedback = true
        } label: {
            SettingsRow(title: "settings.support.feedback") { SettingsChevron() }
        }
        .buttonStyle(SettingsRowButtonStyle())
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("settings.feedback")
    }

    // MARK: The foot

    /// Plain text: the mark, the name and the version, that the app is independent, and the three links: Rate Train Times
    /// (TT-287, D153), Privacy and Schedule data (the licence credit).
    private var foot: some View {
        VStack(spacing: 6) {
            HStack(spacing: TTSpace.s2) {
                Image("TrainTimesSymbol")
                    .resizable()
                    .renderingMode(.template)
                    .foregroundStyle(TTColor.onAccent)
                    .frame(width: 22, height: 22)
                    .background(TTColor.accent)
                    .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                    .environment(\.colorScheme, .light)
                    .accessibilityHidden(true)
                Text("app.name").font(TTFont.footName).foregroundStyle(TTColor.ink)
                Text(verbatim: viewModel.versionValue)
                    .font(TTFont.subhead)
                    .monospacedDigit()
                    .foregroundStyle(TTColor.inkSecondary)
            }
            Text("settings.foot.independent")
                .font(TTFont.footnote)
                .foregroundStyle(TTColor.inkTertiary)
                .multilineTextAlignment(.center)
            HStack(spacing: TTSpace.s2) {
                // The App Store's write-a-review page, so a rider can always rate the app (TT-287, D153).
                footLink("settings.rate", id: "settings.rate") { viewModel.open(.rate) }
                Circle().fill(TTColor.inkTertiary).frame(width: 3, height: 3)
                footLink("settings.privacy", id: "settings.privacy") { viewModel.open(.privacy) }
                Circle().fill(TTColor.inkTertiary).frame(width: 3, height: 3)
                footLink("settings.schedule_data", id: "settings.scheduleData") { viewModel.open(.scheduleData) }
            }
        }
        .frame(maxWidth: .infinity)
    }

    private func footLink(_ title: LocalizedStringKey, id: String, action: @escaping () -> Void) -> some View {
        Button(feel: .press, action: action) {
            Text(title)
                .font(TTFont.badge)
                .foregroundStyle(TTColor.inkSecondary)
                .frame(minHeight: TTSize.targetMin)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }

    /// Under the foot, in a dashed outline with no shadow: "Off", or in amber with a dot what is on, "Delays · Mock time".
    private var testingRow: some View {
        let active = viewModel.isTestingActive
        let outline = RoundedRectangle(cornerRadius: TTRadius.xl, style: .continuous)
        return VStack(spacing: TTSpace.s2) {
            Button(feel: .press) { open(.testing) } label: {
                SettingsRow(title: "settings.testing") {
                    HStack(spacing: 6) {
                        if active { Circle().fill(TTColor.delayInk).frame(width: 8, height: 8) }
                        Text(verbatim: viewModel.testingValue)
                            .font(TTFont.body)
                            .foregroundStyle(active ? TTColor.delayInk : TTColor.inkSecondary)
                            .lineLimit(1)
                    }
                    SettingsChevron()
                }
            }
            .buttonStyle(SettingsRowButtonStyle())
            .clipShape(outline)
            .overlay(outline.strokeBorder(TTColor.controlBorder, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier("settings.testing")
            Text("settings.testing.caption")
                .font(TTFont.footnote)
                .foregroundStyle(TTColor.inkTertiary)
                .frame(maxWidth: .infinity)
        }
    }
}

extension SettingsViewModel.NotificationDot {
    /// Accent, cancel ink or ink-tertiary.
    var color: Color {
        switch self {
        case .green: TTColor.accent
        case .red: TTColor.cancelInk
        case .grey: TTColor.inkTertiary
        }
    }
}

#Preview {
    SettingsView(viewModel: SettingsViewModel(settings: AppSettings()))
}
