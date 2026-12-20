import SwiftUI

/// Schedule tab (TT-112, D49): the line (code tile, name and a Notice chip) above the route card (D48; a tap on a station
/// opens the picker under the card, in place, D54), the day strip carousel, a status row only while loading, offline or
/// stale, the watched-trip strip once a watched train has left (TT-144), then the to-scale timeline with its rail and
/// cards (TT-113). The header is a top inset over one full-height scroll view, so the timeline scrolls under the glass
/// tab bar at the bottom (D49). There is no Now button: tapping the Schedule tab again scrolls back to Now. Motion (TT-164,
/// D61): the selected day's tile glides to a tapped day, which presses and springs back; a new set of trains cascades in;
/// the Now dot pulses on the way back to Now.
struct ScheduleView: View {
    @Environment(\.scenePhase) private var scenePhase
    let viewModel: ScheduleViewModel
    /// The stations the picker lists (TT-161).
    let stations: any StationRepository
    /// Tap a card: Trip details (TT-118).
    var onOpenTrip: (TripKey) -> Void = { _ in }
    /// The Notice chip: the notice sheet (TT-132).
    var onOpenLineNotice: () -> Void = {}
    /// The one-tap bells and their glass capsule (TT-141, TT-191); nil shows outlined bells that do nothing.
    var bells: AlertBellModel?
    /// On board (TT-172): the ride strip under the day strip while a ride runs; nil shows none.
    var onBoard: OnBoard?
    /// A tap on the ride strip: Trip details in ride mode.
    var onOpenRide: () -> Void = {}

    /// The one formatter (D17), following the Time format setting (TT-105).
    @Environment(\.timeFormatter) private var formatter
    @Environment(\.openURL) private var openURL
    /// The strip's leftmost tile, as its id (0 is Today), for scrolling it to a tile that is out of view. Nil until the
    /// strip has scrolled; it opens on `openingTile`, at Today after the past week.
    @State private var stripPosition: Int?
    /// The station picker, made each time a station row is tapped; open while `isPickingStation` (TT-161, D54).
    @State private var picker: RouteFormViewModel?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.playsScheduleMotion) private var playsMotion
    /// Snapshots freeze the landed card's swell (TT-255).
    @Environment(\.landingSwellFrozenAt) private var landingFrozenAt
    @Environment(\.launchCovers) private var launchCovers
    /// The Now pulse asked for while the launch's splash covered the timeline; it plays as the splash lifts (TT-227).
    @State private var pulseWaits = false
    /// The early-stage Feedback pill at the end of the line row (TT-202, D85).
    @Environment(\.showsFeedbackPill) private var showsFeedbackPill
    /// The app's feedback nudge (TT-228, D112) and whether a sheet or another tab covers Schedule (from `RootView`).
    @Environment(\.feedbackNudge) private var feedbackNudge
    @Environment(\.scheduleCovered) private var scheduleCovered
    /// Automatic direction's look (TT-234, D116), from `RootView`, and whether the Feedback sheet is up, which it counts
    /// as something over Schedule.
    @Environment(\.directionLook) private var direction
    /// False in snapshots behind the first turn's sheet (TT-265), which draw the sheet themselves.
    @Environment(\.presentsIntroSheet) private var presentsIntroSheet
    /// The automatic ride's one-time strip (TT-243, D120), from `RootView`; nil in previews and snapshots of Schedule alone.
    @Environment(\.autoRideStrip) private var autoRideStrip
    /// The money back reminder (TT-289, D155), from `RootView`; nil in previews and snapshots of Schedule alone.
    @Environment(\.lateRides) private var lateRides
    /// The first train strip (TT-288, D159), from `RootView`; nil in previews and snapshots of Schedule alone.
    @Environment(\.firstTrainStrip) private var firstTrainStrip
    /// How many times each card's bell was pointed at after the first train strip's "Pick my train" (TT-288).
    @State private var bellHints: [TripKey: Int] = [:]
    /// The ride opening by itself on each arrival (TT-256, D130), from `RootView`: told what of Schedule's own is up and
    /// its touches.
    @Environment(\.rideOpening) private var rideOpening
    @State private var feedbackOpen = false
    /// The last drag on the timeline, for the rating prompt's 2 s (TT-287, D153): read by its wait, never observed, so a
    /// drag redraws nothing (TT-293, D156).
    @State private var lastDrag = TouchMark()
    /// When the cascade and the Now pulse started, read only by the views that move (TT-164, D61).
    @State private var motion: ScheduleMotionClock
    /// Taps on each day tile, by tile id: each one replays that tile's press.
    @State private var dayTaps: [Int: Int] = [:]
    /// When each day tile last pressed, by tile id.
    @State private var dayPressedAt: [Int: Date] = [:]
    /// The weather sheet, for the day selected when the tile was tapped (TT-226).
    @State private var weatherSheet: WeatherSheetRequest?
    /// Apple's Weather mark and legal link for the sheet, loaded once.
    @State private var weatherCredit: WeatherCredit?

    /// `picker` opens Schedule with the picker already made, for previews and snapshots.
    init(
        viewModel: ScheduleViewModel,
        stations: any StationRepository,
        onOpenTrip: @escaping (TripKey) -> Void = { _ in },
        onOpenLineNotice: @escaping () -> Void = {},
        bells: AlertBellModel? = nil,
        picker: RouteFormViewModel? = nil,
        onBoard: OnBoard? = nil,
        onOpenRide: @escaping () -> Void = {}
    ) {
        self.viewModel = viewModel
        self.stations = stations
        self.onOpenTrip = onOpenTrip
        self.onOpenLineNotice = onOpenLineNotice
        self.bells = bells
        self.onBoard = onBoard
        self.onOpenRide = onOpenRide
        _picker = State(initialValue: picker)
        // A screen made over trains that are already loaded shows them at rest: only a later request cascades.
        _motion = State(
            initialValue: ScheduleMotionClock(cascadeSeen: viewModel.entranceRequest, departureSeen: viewModel.departureRequest)
        )
    }
    /// The rider has dragged the timeline since the last scroll request, so the later scrolls to Now stay out of the way.
    @State private var riderScrolled = false
    /// The latest ask to scroll the timeline, carried out by `ScrollOffsetSetter`.
    @State private var scrollOrder = ScrollOrder()

    var body: some View {
        timeline
            .safeAreaInset(edge: .top, spacing: 0) { header }
            // The timeline moves with the strip under the day strip instead of jumping (TT-175).
            .rideStripMotion(onBoard, autoRide: autoRideStrip, lateRides: lateRides, firstTrain: firstTrainStrip)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(TTColor.canvas)
            // A tap outside the day panel closes it, and still reaches what it lands on (TT-191).
            .simultaneousGesture(TapGesture().onEnded { bells?.closePanel() }, including: isPanelOpen ? .all : .subviews)
            .overlay { pickerLayer.animation(PickerMotion.animation(opening: isPicking), value: isPicking) }
            .overlay(alignment: .bottom) { capsuleLayer }
            .overlay { introLayer.animation(.easeOut(duration: Self.scrimFade), value: direction?.intro?.id) }
            // Automatic direction (TT-234, D116): the look follows what is over Schedule, and a tap on Schedule while it
            // runs (or while the first turn's sheet is on its way, TT-265) means the rider is reading, so its answer asks
            // instead of turning the route.
            .simultaneousGesture(
                TapGesture().onEnded { direction?.touched() }, including: direction?.listensForTouch == true ? .all : .subviews
            )
            .sheet(item: presentsIntroSheet ? introBinding : .constant(nil)) { intro in
                if let look = direction { DirectionIntroSheet(look: look, intro: intro, now: viewModel.now) }
            }
            .onChange(of: directionScene(isActive: scenePhase == .active), initial: true) { _, scene in
                direction?.update(scene)
            }
            .onChange(of: viewModel.isToday) { direction?.update(directionScene(isActive: scenePhase == .active)) }
            // The ride opens by itself only with nothing of Schedule's own up (TT-256, D130).
            .onChange(
                of: isPicking || weatherSheet != nil || feedbackOpen || isPanelOpen || isIntroUp || isRefundUp || isFirstTrainUp,
                initial: true
            ) { _, busy in
                rideOpening?.scheduleBusy = busy
            }
            .onDisappear { bells?.closePanel() }
            .toolbar(.hidden, for: .navigationBar)
            .task {
                // With motion, an open is one arrival (TT-293, D156); snapshots load at once.
                viewModel.playsArrival = playsMotion
                await viewModel.loadIfNeeded()
            }
            .task { await viewModel.runClock() }
            // Live status every 30 s, and at once on coming back to the foreground (TT-131).
            .task(id: scenePhase) {
                guard scenePhase == .active else { return }
                await viewModel.pollLiveStatus()
            }
            .onChange(of: viewModel.entranceRequest) { startEntrance() }
            // The Feedback button asks after 4 s of a still Schedule (TT-228); anything that breaks the stillness cancels it.
            .task(id: nudgeStillness) { await waitToAskForFeedback() }
            // iOS's rating prompt at a good moment, after 2 s of the same stillness (TT-287, D153).
            .asksForRating(rest: nudgeStillness, busy: feedbackOpen, touchedAt: { lastDrag.at }) { viewModel.ratingScreen }
            .onChange(of: viewModel.nowPulse) { startPulse() }
            .onChange(of: viewModel.departureRequest) { startDeparture() }
            .onChange(of: viewModel.landingRequest) { startLanding() }
            // A turn made under the launch's splash trades its names once the splash has gone (TT-235, D116).
            .onChange(of: launchCovers, initial: true) { _, covers in viewModel.setSplashCovers(covers) }
            // The launch's splash lifted (TT-227): the cascade and the Now pulse that waited under it play now.
            .onChange(of: launchCovers) { _, covers in
                guard !covers else { return }
                if motion.cascadeSeen != viewModel.entranceRequest { startEntrance() }
                if pulseWaits {
                    pulseWaits = false
                    startPulse()
                }
            }
            // Now plays each time the timeline shows again: back to the tab, back to the app (TT-197, D80). The launch's own
            // play waits for its scroll to settle, so the first appearance asks for nothing. After more than 10 min out of
            // view, on another tab or in the background, the tab coming back returns to Now on Today (TT-246).
            .onAppear {
                if viewModel.isInView {
                    viewModel.timelineAppeared()
                } else {
                    comeBack(fromTab: true)
                }
            }
            .onDisappear { viewModel.leftView() }
            // The weather (TT-226): asked for when Schedule shows, on each return to the foreground and for a new From station.
            .task(id: WeatherRefresh(station: viewModel.route?.from.id, isActive: scenePhase == .active)) {
                guard scenePhase == .active else { return }
                await viewModel.weather.refresh(for: viewModel.route?.from)
            }
            // Reported once this visit's refresh has finished (TT-284): a tile waiting for its first answer never counts.
            .onChange(of: viewModel.weather.unavailableToReport(on: viewModel.selectedDay), initial: true) { _, reason in
                viewModel.weather.showedUnavailable(reason)
            }
            .onDisappear { viewModel.weather.visitStarted() }
            // The money back sheet behind the strip's See how (TT-289, D155).
            .refundSheet(lateRides, formatter: formatter)
            // The first train strip (TT-288, D159): it shows once the cards are in on Today, and its sheet's "Pick my
            // train" goes back to Now and points at the next train's bell.
            .firstTrainSheet(firstTrainStrip)
            .onChange(of: firstTrainReady, initial: true) { _, ready in firstTrainStrip?.scheduleReady = ready }
            .onChange(of: firstTrainStrip?.pickRequest) { pointAtNextBell() }
            .sheet(item: $weatherSheet) { request in
                if let sheet = viewModel.weather.sheet(on: request.day, formatter: formatter) {
                    WeatherSheetView(sheet: sheet, credit: weatherCredit)
                        .task {
                            if weatherCredit == nil { weatherCredit = await viewModel.weather.attribution() }
                        }
                }
            }
            // Back after more than 10 min away, the timeline returns to Now on Today (TT-222). `RootView` keeps the moment
            // the app went to the background, whichever tab is shown (TT-246).
            .onChange(of: scenePhase) { _, phase in
                switch phase {
                case .background:
                    feedbackNudge?.wentToBackground()
                    direction?.wentToBackground()
                case .active:
                    feedbackNudge?.cameToForeground()
                    comeBack(fromTab: false)
                default: break
                }
            }
    }

    /// Back to Schedule: the app came to the foreground, or Schedule's tab came back from another (`fromTab`, TT-246). The
    /// look decides first, 1 s at most, so there is one arrival and one Now play (TT-234, D116).
    private func comeBack(fromTab: Bool) {
        let scene = directionScene(isActive: true)
        let look = direction
        let model = viewModel
        Task {
            switch (look, fromTab) {
            case (let found?, true): await model.cameIntoView { await found.cameBack(scene) }
            case (let found?, false): await model.cameToForeground { await found.cameBack(scene) }
            case (nil, true): await model.cameIntoView()
            case (nil, false): await model.cameToForeground()
            }
        }
    }

    // MARK: Automatic direction (TT-234, D116)

    /// What the look needs from Schedule: whether it is in front with nothing over it. The station picker, the weather
    /// sheet, the Feedback sheet, the train question and the ride strip count as something over it, as does a bell's capsule;
    /// the look's own first-turn sheet does not (TT-265), so the strip is read from On board alone here.
    private func directionScene(isActive: Bool) -> DirectionLook.Scene {
        DirectionLook.Scene(
            isActive: isActive,
            isInFront: !scheduleCovered,
            isBusy: isPicking || weatherSheet != nil || feedbackOpen || isRefundUp || isFirstTrainUp
                || RideStripContent(onBoard) != .otherwise,
            hasBellCapsule: bells?.capsule != nil,
            launchCovers: launchCovers,
            reduceMotion: reduceMotion
        )
    }

    /// What Schedule's glass capsule shows: a bell's capsule, or Automatic direction's while no bell's is up.
    private var stageCapsule: StageCapsule? {
        if let capsule = bells?.capsule { return .bell(capsule) }
        return direction?.capsule.shown.map(StageCapsule.direction)
    }

    /// "Now from Union" with Undo, "Trains from Union?" with Switch, or the line after Undo. At most `maxWidth` wide: only
    /// the station's name is cut. A finger on it holds it.
    private func directionCapsule(_ capsule: DirectionCapsule, look: DirectionLook, maxWidth: CGFloat) -> some View {
        let line = capsule.line
        return AlertCapsuleView(
            glyph: .location,
            words: capsule.words,
            nameLine: AlertCapsuleView.NameLine(before: line.before, name: line.name, after: line.after),
            action: capsule.actionKey.map { key in
                // Undo and Switch play the look's own feels (Tap, the swap's Tap).
                AlertCapsuleView.Action(title: LocalizedStringKey(key), feel: nil) {
                    Task {
                        if case .turned = capsule.kind { await look.undo() } else { await look.switchRoute() }
                    }
                }
            },
            id: "direction.capsule",
            actionID: "direction.capsule.action"
        )
        .frame(maxWidth: maxWidth)
        .simultaneousGesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in look.capsule.hold(true) }
                .onEnded { _ in look.capsule.hold(false) }
        )
    }

    // MARK: Feedback nudge (TT-228, D112; TT-252, D128)

    /// What the Feedback button's wait needs from Schedule: its trains on screen and nothing over or in front of them.
    private var nudgeStillness: FeedbackNudge.Stillness {
        let isLoaded = switch viewModel.content {
        case .timeline, .noTrains: true
        case .loading, .noConnection, .failed: false
        }
        // The automatic ride's one-time strip counts as a ride strip (TT-243).
        let rideStrip = RideStripContent(onBoard, autoRide: autoRideStrip, lateRides: lateRides, firstTrain: firstTrainStrip)
        return FeedbackNudge.Stillness(
            isActive: scenePhase == .active,
            isLoaded: isLoaded,
            launchCovers: launchCovers,
            isCovered: scheduleCovered || weatherSheet != nil || isIntroUp || isRefundUp || isFirstTrainUp,
            isPicking: isPicking,
            // Automatic direction's capsule counts too, and a turn starts the wait again (TT-234).
            hasCapsule: bells?.capsule != nil || direction?.capsule.shown != nil,
            hasRideStrip: rideStrip != .otherwise,
            // A scroll by hand is `FeedbackNudge.touched()`, which redraws nothing (TT-293, D156).
            touches: dayTaps.values.reduce(0, +) + viewModel.turns,
            // The open's arrival plays: the 1.5 s count from its end (TT-293, D156).
            isArriving: viewModel.isArriving
        )
    }

    /// While Schedule stays still, the button asks when the rule says: 1.5 s after it became still on each app open, then
    /// every 2 min (TT-252, D128). A change to the stillness, a touch among them, cancels the task and starts the wait
    /// again. Nothing plays where Schedule's motion is off (snapshots).
    private func waitToAskForFeedback() async {
        guard showsFeedbackPill, playsMotion, nudgeStillness.isStill, let nudge = feedbackNudge else { return }
        await nudge.playWhileStill()
    }

    // MARK: Motion (TT-164, D61)

    /// The cards' cascade: pending (every card at its first pose, unseen) from the tap that asks for new trains until the
    /// start is taken, just after the frame that puts them on screen. The cards work it out from the clock themselves, so
    /// the start and the end redraw them alone.
    private var cascade: CascadeCue {
        CascadeCue(
            clock: motion, request: viewModel.entranceRequest, awaitsNewTrains: viewModel.awaitsNewTrains, plays: playsMotion
        )
    }

    /// The start is taken on the main actor's next turn, after the frame that draws the new cards: building that frame
    /// can take a moment, and a start taken before it would skip the cascade's first frames.
    private func startEntrance() {
        let request = viewModel.entranceRequest
        let motion = motion
        guard playsMotion else {
            motion.cascadeSeen = request
            return
        }
        // Under the launch's splash the cards wait at their first pose, unseen; the cascade starts as it lifts.
        guard !launchCovers else { return }
        Task { @MainActor in
            // A newer request takes its own start.
            guard request == viewModel.entranceRequest else { return }
            let start = Date()
            motion.cascadeSeen = request
            motion.cascadeStart = start
            try? await Task.sleep(for: .seconds(CascadeMotion.duration))
            if motion.cascadeStart == start { motion.cascadeStart = nil }
        }
    }

    /// A train leaving (TT-203, D86): the cards it moves and the Now line work it out from the clock.
    private var departure: DepartureCue {
        DepartureCue(
            clock: motion, request: viewModel.departureRequest, departing: viewModel.departing, lead: viewModel.departureLead,
            next: viewModel.departureNext, glide: viewModel.departureGlide, plays: playsMotion
        )
    }

    /// The card See trains landed on (TT-255): its swell, at rest unless it plays. Nothing under Reduce Motion.
    private var landing: LandingCue {
        LandingCue(clock: motion, plays: playsMotion && !reduceMotion, frozenAt: landingFrozenAt)
    }

    /// The swell starts once the scroll's glide or the new trains' cascade has brought the card in (`LandingSwell.wait`);
    /// a newer landing takes its own start.
    private func startLanding() {
        let request = viewModel.landingRequest
        let motion = motion
        guard playsMotion, !reduceMotion else { return }
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(LandingSwell.wait))
            guard request == viewModel.landingRequest else { return }
            let start = Date()
            motion.landingStart = start
            try? await Task.sleep(for: .seconds(LandingSwell.duration))
            if motion.landingStart == start { motion.landingStart = nil }
        }
    }

    /// Started on the next turn, like the cascade, so its first frames are drawn.
    private func startDeparture() {
        let request = viewModel.departureRequest
        let motion = motion
        guard playsMotion else {
            motion.departureSeen = request
            return
        }
        Task { @MainActor in
            guard request == viewModel.departureRequest else { return }
            let start = Date()
            motion.departureSeen = request
            motion.departureStart = start
            try? await Task.sleep(for: .seconds(DeparturePlay.duration))
            if motion.departureStart == start { motion.departureStart = nil }
        }
    }

    /// Started on the next turn too, like the cascade, so its first frames are drawn. Under Reduce Motion it is a fade.
    private func startPulse() {
        guard playsMotion else { return }
        guard !launchCovers else {
            pulseWaits = true
            return
        }
        let pulse = viewModel.nowPulse
        let motion = motion
        Task { @MainActor in
            guard pulse == viewModel.nowPulse else { return }
            let start = Date()
            motion.pulseStart = start
            try? await Task.sleep(for: .seconds(NowPulse.duration))
            if motion.pulseStart == start { motion.pulseStart = nil }
        }
    }

    /// Room for a slow frame after a day tap: the press's animation starts only after it.
    private static let slowFrameRoom = 0.3

    /// The tapped day presses (not under Reduce Motion), then the day is selected.
    private func tapDay(_ tile: StripTile) {
        // The selected tile's accent shape is drawn apart from it, so pressing it would shrink only its label. A tile still in
        // its last press, or in the slow frame before it, does not press again: two runs of its animation would add up.
        let pressedAt = dayPressedAt[tile.id] ?? .distantPast
        if playsMotion, !reduceMotion, tile.day != viewModel.selectedDay,
           Date().timeIntervalSince(pressedAt) > DayPressMotion.duration + Self.slowFrameRoom {
            dayPressedAt[tile.id] = Date()
            dayTaps[tile.id, default: 0] += 1
        }
        direction?.touched()
        rideOpening?.touched()
        Task { await viewModel.dayTapped(tile.day) }
    }

    // MARK: Header

    /// Everything above the timeline, on a canvas background that also covers the status bar, with a 16 pt fade under it.
    private var header: some View {
        VStack(alignment: .leading, spacing: TTSpace.s3) {
            routeBlock(picking: picking)
                .padding(.horizontal, TTSpace.s5)
            // The day strip fades out under the veil while picking (it is not tappable) and back on close.
            dayStrip
                .opacity(isPicking ? 0 : 1)
                .allowsHitTesting(!isPicking)
                .animation(isPicking ? .easeOut(duration: 0.22) : .easeIn(duration: 0.20), value: isPicking)
            if let mode = viewModel.statusRowMode(formatter) {
                FreshnessLine(mode: mode)
                    .tracksInterest("schedule.freshness")
                    .padding(.horizontal, TTSpace.s5)
                    .padding(.top, -TTSpace.s1)
            }
            // The ride strip takes the watched-trip strip's place while a ride runs (Live-Schedule), and the one-time strips
            // (the automatic ride's, TT-243) until it is answered. Its own view reads the ride, so the ride's
            // every-second changes redraw the strip alone.
            RideStripSlot(
                onBoard: onBoard, autoRide: autoRideStrip, lateRides: lateRides, firstTrain: firstTrainStrip, onOpen: onOpenRide
            ) {
                if let strip = viewModel.watchedStrip(formatter) {
                    WatchedTripStripView(strip: strip, onOpen: { onOpenTrip(strip.id) }) {
                        withAnimation(.easeOut(duration: 0.2)) { viewModel.dismissWatchedStrip(strip.id) }
                    }
                    .id(strip.id)
                    .transition(.opacity)
                    .padding(.horizontal, TTSpace.s5)
                }
            }
        }
        .padding(.top, TTSpace.s3)
        .padding(.bottom, TTSpace.s3)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(TTColor.canvas.ignoresSafeArea(edges: .top))
        .overlay(alignment: .bottom) {
            LinearGradient(colors: [TTColor.canvas, TTColor.canvas.opacity(0)], startPoint: .top, endPoint: .bottom)
                .frame(height: Self.edgeFade)
                .offset(y: Self.edgeFade)
                .allowsHitTesting(false)
        }
    }

    /// The canvas's `.edge-top`.
    private static let edgeFade: CGFloat = 16

    /// The line first, then the route card (D49, D48); tapping a station opens the picker for it (D54).
    private func routeBlock(picking: RouteCard.Picking?) -> some View {
        VStack(alignment: .leading, spacing: Self.lineRowGap) {
            lineRow
            RouteCard(
                from: viewModel.route?.from.name,
                to: viewModel.route?.to.name,
                fromID: "schedule.from",
                toID: "schedule.to",
                onTap: { openPicker($0) },
                picking: picking,
                swapID: "schedule.swap",
                onSwap: { Task { await viewModel.swap() } },
                // A turn nobody tapped plays the calm swap (TT-235, D116); where motion is off the names simply change.
                turn: playsMotion ? viewModel.turnToken : nil,
                marksFrom: viewModel.marksFrom,
                // AUTO under the arrows while the app turns the route by itself (TT-265, D135).
                autoMark: direction?.showsMark == true,
                autoMarkPops: direction?.markPops ?? 0
            )
        }
    }

    // MARK: The first turn's sheet (TT-265, D135)

    private var isIntroUp: Bool { direction?.intro != nil }

    /// The money back sheet is up (TT-289, D155): something over Schedule, as the weather sheet is.
    private var isRefundUp: Bool { lateRides?.showsSheet ?? false }

    // MARK: The first train strip (TT-288, D159)

    /// Its sheet is up: something over Schedule, as the weather sheet is.
    private var isFirstTrainUp: Bool { firstTrainStrip?.intro != nil }

    /// The strip waits for the cards on Today and the open's arrival to end (TT-293, D156), so it drops in after the
    /// timeline has settled; once in, a later arrival (a return to the app) leaves it where it is.
    private var firstTrainReady: Bool {
        guard viewModel.isToday, case .timeline = viewModel.content else { return false }
        return firstTrainStrip?.scheduleReady == true || !viewModel.isArriving
    }

    /// "Pick my train": back to Now, then the next train's bell pops once, `FirstTrainStrip.hintDelay` after the sheet
    /// starts to go. Silent: nothing was tapped.
    private func pointAtNextBell() {
        Task {
            await viewModel.backToNow()
            try? await Task.sleep(for: FirstTrainStrip.hintDelay)
            guard let next = viewModel.nextDepartureId else { return }
            bellHints[next, default: 0] += 1
        }
    }

    /// The sheet shows the look's intro; a swipe down closes it as a tap outside does.
    private var introBinding: Binding<DirectionIntro?> {
        Binding(
            get: { direction?.intro },
            set: { if $0 == nil { direction?.closeIntro(gotIt: false) } }
        )
    }

    /// Behind the sheet (boards 21 to 25): Schedule dims under the scrim, but the line row and the route card stay bright
    /// above it in their places, so the rider sees the AUTO the sheet talks about. A tap anywhere on it closes the sheet.
    @ViewBuilder private var introLayer: some View {
        if let look = direction, look.intro != nil {
            ZStack(alignment: .top) {
                TTColor.scrim
                    .ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture { look.closeIntro(gotIt: false) }
                    .accessibilityHidden(true)
                // A picture of the route block: no buttons or ids of its own beside the real ones under the scrim.
                routeBlock(picking: nil)
                    .padding(.horizontal, TTSpace.s5)
                    .padding(.top, TTSpace.s3)
                    .allowsHitTesting(false)
                    .accessibilityElement(children: .ignore)
                    .accessibilityHidden(true)
            }
            .transition(.opacity)
        }
    }

    /// The scrim's fade, with the sheet's rise.
    private static let scrimFade: TimeInterval = 0.35

    // MARK: Station picker

    /// A tap on a station row: the picker opens for that field, or moves to it while open.
    private func openPicker(_ stop: RouteCard.Stop) {
        let field: RouteFormViewModel.Field = stop == .from ? .from : .to
        if let picker, picker.isPickingStation {
            picker.open(field)
            return
        }
        let model = RouteFormViewModel(route: viewModel.route, repository: stations, recents: viewModel.recents)
        // The stations first, then the picker: arriving a moment into the reveal, every row at once, they stalled the X
        // turning in and made the list jump to its full height (TT-196). The load is one hop to the feed store.
        Task {
            await model.loadStations()
            model.open(field)
            picker = model
        }
    }

    /// The tapped row as the search field, with the current station as a grey hint, and the X in the swap button's place.
    private var picking: RouteCard.Picking? {
        guard let picker, picker.isPickingStation else { return nil }
        return RouteCard.Picking(
            stop: picker.pickingField == .from ? .from : .to,
            query: picker.query,
            current: picker.pickingStationName,
            cancelID: "schedule.cancel",
            onQuery: { picker.query = $0 },
            onSubmit: { if picker.pickFirstMatch() { apply(picker) } },
            onCancel: { picker.closeStations() }
        )
    }

    private var isPicking: Bool { picker?.isPickingStation ?? false }

    /// The list is revealed from the card's bottom edge, and the card squares off its bottom corners to meet it; the day
    /// strip and timeline recede under a frosted veil (no dark scrim). A tap on the veil, the X or a swipe down on the list
    /// cancels; a pick applies at once. The layer stays in place so that the veil and the list can play their exit.
    private var pickerLayer: some View {
        VStack(spacing: 0) {
            // An unseen copy of the line row and the card, as tall as they are in the header, so the veil and the list
            // start right under the card whatever the line row holds.
            routeBlock(picking: nil)
                .padding(.horizontal, TTSpace.s5)
                .padding(.top, TTSpace.s3)
                .hidden()
                .allowsHitTesting(false)
            ZStack(alignment: .top) {
                if let picker, picker.isPickingStation {
                    veil
                        .onTapGesture { picker.closeStations() }
                        .accessibilityHidden(true)
                        .transition(.pickerVeil)
                }
                // The panel is the only child of its own container, so the reveal measures the panel and nothing else.
                ZStack(alignment: .top) {
                    if let picker, picker.isPickingStation {
                        StationPickerPanel(
                            viewModel: picker,
                            onPick: { if picker.pick($0) { apply(picker) } },
                            onPickRoute: { route in
                                picker.choose(route)
                                Task { await viewModel.show(route) }
                            },
                            onCancel: { picker.closeStations() }
                        )
                        .transition(.pickerPanel(reduceMotion: reduceMotion))
                    }
                }
                .padding(.horizontal, TTSpace.s5)
            }
        }
        // Closed, the layer is only its hidden copy, and every touch goes through to the screen.
        .allowsHitTesting(isPicking)
    }

    /// The timeline and day strip behind the picker, frosted instead of dimmed (Grigor, 2026-11-10: the dark scrim looked
    /// wrong): `.regularMaterial` under the `Veil` tint. It starts at the card's bottom edge and takes the taps that cancel.
    private var veil: some View {
        Rectangle()
            .fill(.regularMaterial)
            .overlay(TTColor.veil)
            // The header above the card is plain canvas, so a veil that starts square at the card's bottom edge left a hard
            // tonal line in the side margins (light mode). Its first points fade back to canvas instead, as the approved
            // frame eases the tone. A colour gradient, not a mask: a mask drops the material (and the layer render's tint).
            .overlay(alignment: .top) {
                LinearGradient(colors: [TTColor.canvas, TTColor.canvas.opacity(0)], startPoint: .top, endPoint: .bottom)
                    .frame(height: Self.veilRamp)
                    .allowsHitTesting(false)
            }
            .contentShape(Rectangle())
    }

    /// How far the veil takes to reach full strength below the card's bottom edge.
    private static let veilRamp: CGFloat = 40

    /// A pick that completed the route: show it, which saves it and adds it to Recent.
    private func apply(_ picker: RouteFormViewModel) {
        Task {
            if let route = await picker.route() { await viewModel.show(route) }
        }
    }

    /// The GO line code tile and the line's name in 26 pt bold, with the amber Notice chip and, in the early stage, the
    /// Feedback pill at the end of the row.
    @ViewBuilder private var lineRow: some View {
        if let line = viewModel.route?.line {
            HStack(spacing: Self.lineRowGap) {
                LineTile(line: line)
                Text(verbatim: line.name)
                    .font(TTFont.lineName)
                    .tracking(-0.6)
                    .foregroundStyle(TTColor.ink)
                    .lineLimit(1)
                    // Laid out before the Feedback pill, which drops its label rather than cut the name (TT-202).
                    .layoutPriority(1)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("schedule.line")
                    .tracksInterest("schedule.line")
                Spacer(minLength: 0)
                if !viewModel.lineNotices.isEmpty {
                    noticeChip(compact: showsFeedbackPill)
                }
                if showsFeedbackPill {
                    ScheduleFeedbackEntry(compact: !viewModel.lineNotices.isEmpty, onSheet: { feedbackOpen = $0 })
                }
            }
            .frame(height: LineTile.size)
            .padding(.leading, 2)
        }
    }

    /// The canvas's 10 pt between the line row and the card, and between the tile and the name.
    private static let lineRowGap: CGFloat = 10

    /// "Notice" in amber: 30 pt tall, with a 44 pt tall target that takes only the chip's height in the row. Beside the
    /// Feedback pill, both are glyphs in 30 pt circles, so the longest line name ("Lakeshore West") is never cut (TT-266,
    /// D138); alone, the word fits beside every GO line's name.
    private func noticeChip(compact: Bool) -> some View {
        Button(feel: .press, action: onOpenLineNotice) {
            HStack(spacing: 5) {
                Image(systemName: "exclamationmark.triangle")
                    .font(.system(size: TTSize.iconSM + 1, weight: .semibold))
                if !compact {
                    Text("schedule.notice_chip")
                        .font(TTFont.badgeLarge)
                        .tracking(-0.2)
                }
            }
            .foregroundStyle(TTColor.delayInk)
            .padding(.leading, compact ? 0 : 10)
            .padding(.trailing, compact ? 0 : TTSpace.s3)
            .frame(width: compact ? 30 : nil, height: 30)
            .background(TTColor.delayFill, in: Capsule())
            .padding(.vertical, 7)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleStyle())
        .padding(.vertical, -7)
        .fixedSize()
        .accessibilityLabel(Text("schedule.line_notice"))
        .accessibilityIdentifier("schedule.lineNotice")
    }

    // MARK: Weather (TT-226)

    private var weatherTile: WeatherTile { viewModel.weather.tile(on: viewModel.selectedDay) }

    /// The tile pinned at the left of the day strip, its left edge on the route card's.
    private var weatherTileView: some View {
        WeatherTileView(tile: weatherTile, animates: playsMotion) {
            let day = viewModel.selectedDay
            guard let sheet = viewModel.weather.sheet(on: day, formatter: formatter) else { return }
            viewModel.weather.opened(sheet, on: day)
            weatherSheet = WeatherSheetRequest(day: day)
        }
        .padding(.leading, TTSpace.s5)
    }

    private struct WeatherSheetRequest: Identifiable {
        let day: ServiceDay
        var id: ServiceDay { day }
    }

    private struct WeatherRefresh: Equatable {
        let station: String?
        let isActive: Bool
    }

    // MARK: Day strip

    /// The weather tile, then the days scrolling beside it (TT-226).
    private var dayStrip: some View {
        HStack(spacing: 0) {
            weatherTileView
            days
        }
    }

    /// A swipeable row of 60 × 48 pt tiles: the previous 7 days, Today and every day of the schedule after it (D49, D53). It
    /// opens with Today first, so the past week is a swipe to the right. Beside the weather tile (TT-226) the days rest 16 pt
    /// from its right edge and fade out over the 12 pt before it, so yesterday still peeks there; four whole days show and
    /// the strip bleeds to the right screen edge under a 16 pt fade. It snaps tile by tile. A tile's id is its place counted
    /// from Today: 0 is Today, -1 yesterday.
    private var days: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            LazyHStack(spacing: TTSpace.s2) {
                ForEach(stripTiles) { tile in
                    DayCell(
                        weekday: tile.id == 0 ? String(localized: "button.today") : tile.day.weekdayShort,
                        day: "\(tile.day.day)",
                        isSelected: tile.day == viewModel.selectedDay,
                        isToday: tile.id == 0,
                        drawsSelection: false
                    ) {
                        tapDay(tile)
                    }
                    .accessibilityIdentifier("schedule.day.\(tile.id)")
                    .dayPress(dayTaps[tile.id, default: 0], animated: playsMotion && !reduceMotion)
                }
            }
            .scrollTargetLayout()
            .background(alignment: .leading) { selectionTile }
            // Room for the tile shadow inside the clipped strip.
            .padding(.vertical, Self.shadowRoom)
        }
        .contentMargins(.leading, TTSpace.s4, for: .scrollContent)
        .contentMargins(.trailing, TTSpace.s5, for: .scrollContent)
        .scrollTargetBehavior(.viewAligned)
        .scrollPosition(id: stripBinding)
        .mask {
            HStack(spacing: 0) {
                LinearGradient(colors: [.clear, .black], startPoint: .leading, endPoint: .trailing)
                    .frame(width: Self.weatherFade)
                Rectangle()
                LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing)
                    .frame(width: Self.edgeFade)
            }
        }
        // "Show Monday" and picking another day bring an out-of-view tile to the start; Today brings the strip back.
        .onChange(of: viewModel.selectedDay) { showSelectedDay() }
        // Tapping the Schedule tab again returns to Today and Now: the strip comes back to Today too, though Today was selected.
        .onChange(of: viewModel.scrollRequest) {
            guard viewModel.isToday, let first = stripPosition, first != 0 else { return }
            withAnimation(.easeOut(duration: 0.3)) { stripPosition = 0 }
        }
        .frame(height: DayCell.size.height + 2 * Self.shadowRoom)
        .padding(.vertical, -Self.shadowRoom)
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isTabBar)
    }

    /// A strip tile. Its id is the one the strip's scroll position and the UI identifier use, counted from Today, so the
    /// `ForEach` identity and the position agree (D53).
    private struct StripTile: Identifiable {
        let id: Int
        let day: ServiceDay
    }

    private var stripTiles: [StripTile] {
        viewModel.stripDays.enumerated().map { StripTile(id: $0.offset - ScheduleViewModel.pastDayCount, day: $0.element) }
    }

    /// The scroll position, reading `openingTile` until the strip has scrolled, so it opens there on its first layout.
    private var stripBinding: Binding<Int?> {
        Binding(get: { stripPosition ?? openingTile }, set: { stripPosition = $0 })
    }

    /// The tile the strip opens on: Today (0), or the selected day when that is not one of the first five tiles from Today.
    private var openingTile: Int {
        let selected = viewModel.stripIndex(of: viewModel.selectedDay) ?? 0
        return (0..<Self.fullTiles).contains(selected) ? 0 : selected
    }

    /// Brings the selected day's tile to the start of the strip when it is not among the five whole tiles. Before the strip
    /// has scrolled, the binding's `openingTile` does it.
    private func showSelectedDay() {
        let index = viewModel.stripIndex(of: viewModel.selectedDay) ?? 0
        guard let first = stripPosition, index < first || index >= first + Self.fullTiles else { return }
        withAnimation(.easeOut(duration: 0.3)) { stripPosition = index }
    }

    private static let shadowRoom: CGFloat = 2
    /// Tiles that show whole at the start of the strip, beside the weather tile.
    private static let fullTiles = 4
    /// The days fade out over this much before the weather tile.
    private static let weatherFade: CGFloat = 12

    /// The selected day's accent tile, one shape under the tiles (which leave the selected one see-through), so that it
    /// glides from the old day to the new one on `TTMotion.glide`, passing under the days between, as on the board. Placed by
    /// the tile's index: the lazy strip may not have built the old day's tile to match a geometry to. It glides only when
    /// the rider picks a day (`daySelection`), so the strip shifting at midnight moves it with the tiles. Reduce Motion: it
    /// jumps.
    @ViewBuilder private var selectionTile: some View {
        if let index = viewModel.stripIndex(of: viewModel.selectedDay) {
            RoundedRectangle(cornerRadius: TTRadius.md)
                .fill(TTColor.accent)
                .frame(width: DayCell.size.width, height: DayCell.size.height)
                .offset(x: CGFloat(index + ScheduleViewModel.pastDayCount) * (DayCell.size.width + TTSpace.s2))
                .animation(playsMotion && !reduceMotion ? TTMotion.glide : nil, value: viewModel.daySelection)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }

    // MARK: Timeline

    /// The to-scale timeline (TT-111 layout, TT-113 drawing), its loading skeleton, or an empty state card (TT-115).
    /// One scroll view holds them all, so a scroll request still lands when the content changes with it. It scrolls under
    /// the tab bar, with the bottom edge softened by the system on iOS 26 and later.
    private var timeline: some View {
        ScrollView {
            Group {
                switch viewModel.content {
                case .loading:
                    ScheduleLoadingTimeline(now: viewModel.now, formatter: formatter)
                case .timeline:
                    ScheduleTimeline(
                        viewModel: viewModel, formatter: formatter, onOpen: onOpenTrip, bell: bell(for:), shakes: shakes(for:),
                        onBell: tapBell(_:), cascade: cascade, departure: departure, motion: motion, outgoing: outgoing,
                        outgoingBell: outgoingBell(for:), riding: onBoard?.riddenTrain, landing: landing,
                        landingCard: viewModel.landedCard, bellHint: { bellHints[$0] ?? 0 }
                    )
                    .background(
                        ScrollOffsetSetter(
                            offset: viewModel.scrollOffset, order: scrollOrder, place: viewModel.timelinePlace,
                            meter: viewModel.openMeter
                        )
                    )
                // The empty states only fade in with a new set of trains, never cascade.
                case .noTrains(let title, let message, let showDay):
                    noTrains(title: title, message: message, showDay: showDay)
                        .cascadeEntrance(cascade, order: 0, moves: false)
                case .noConnection:
                    noConnection
                        .cascadeEntrance(cascade, order: 0, moves: false)
                case .failed:
                    timetableFailed
                }
            }
        }
        .softBottomEdge()
        .refreshable { await viewModel.refresh() }
        .onChange(of: viewModel.scrollRequest) { previous, _ in
            riderScrolled = false
            scroll(animated: previous != 0 && !viewModel.scrollJumps)
        }
        // The cards are measured after the first scroll, which moves Now: correct it (D49).
        .onChange(of: viewModel.settleRequest) {
            settle()
        }
        // And again a moment after the request, when the content was not laid out yet at the first scroll (D52).
        .onChange(of: viewModel.rescrollRequest) {
            settle()
        }
        // Each drag event: nothing here may change what Schedule draws, or every event rebuilds the whole day (TT-293, D156).
        .simultaneousGesture(DragGesture(minimumDistance: 4).onChanged { _ in
            if !riderScrolled { riderScrolled = true }
            direction?.touched()
            rideOpening?.touched()
            viewModel.openMeter.riderScrolled()
            // A scroll starts the Feedback button's and the rating prompt's waits again (TT-228, TT-287), without redrawing
            // Schedule.
            feedbackNudge?.touched()
            lastDrag.at = Date()
            // A scroll closes the day panel (TT-191).
            if isPanelOpen { bells?.closePanel() }
        })
        .accessibilityIdentifier("schedule.timeline")
    }

    /// Today shows Now near the top, another day its first train, a landing its card (TT-255): `ScrollOffsetSetter` moves
    /// the scroll view there.
    private func scroll(animated: Bool) {
        scrollOrder = ScrollOrder(token: scrollOrder.token + 1, animated: animated)
    }

    /// The request's place again, unless the rider has taken over the scrolling: a correction, never a second glide. It
    /// waits for the request's glide to end and then moves the last points without animation; closer than 1 pt it does
    /// nothing (TT-293, D156).
    private func settle() {
        guard !riderScrolled else { return }
        scrollOrder = ScrollOrder(token: scrollOrder.token + 1, corrects: true)
    }

    // MARK: Alerts

    private func train(_ id: TripKey) -> (trip: Trip, route: Route)? {
        guard let route = viewModel.route, let departure = viewModel.departures.first(where: { $0.id == id }) else { return nil }
        return (departure.trip, route)
    }

    private func bell(for id: TripKey) -> AlertBellModel.Bell {
        guard let bells, let train = train(id) else { return .off }
        return bells.bell(for: train.trip, on: train.route)
    }

    /// The trains a turn has just replaced (TT-235, D116), while the new ones they fade over are the latest and motion plays.
    private var outgoing: ScheduleViewModel.OutgoingTrains? {
        guard playsMotion, let outgoing = viewModel.outgoing, outgoing.request == viewModel.entranceRequest else { return nil }
        return outgoing
    }

    /// A fading card's bell as it stood.
    private func outgoingBell(for id: TripKey) -> AlertBellModel.Bell {
        guard let bells, let outgoing = viewModel.outgoing,
              let departure = outgoing.departures.first(where: { $0.id == id }) else { return .off }
        return bells.bell(for: departure.trip, on: outgoing.route)
    }

    private func shakes(for id: TripKey) -> Int {
        guard let bells, let train = train(id) else { return 0 }
        return bells.shakes(for: train.trip)
    }

    private func tapBell(_ id: TripKey) {
        guard let train = train(id) else { return }
        tapBell(train.trip, on: train.route)
    }

    private func tapBell(_ trip: Trip, on route: Route) {
        guard let bells else { return }
        Task { await bells.tap(trip, on: route) }
    }

    private var isPanelOpen: Bool { bells?.capsule?.isPanelOpen ?? false }

    /// The glass capsule 12 pt above the tab bar (TT-191, D71): "In My trains · 7:32 AM" with Repeat, which grows it into the
    /// day panel; "Removed · 7:32 AM" with Undo; "Couldn't …" with Try again; "Tap the bell on a train" after the Alerts
    /// tab's "Add alert". The timeline fades under it. One at a time (`GlassCapsuleStage`).
    ///
    /// Automatic direction's capsule (TT-234, D116) shows in the same place while no bell's capsule is up: it fades in
    /// and out where it stands, with no veil.
    @ViewBuilder private var capsuleLayer: some View {
        if bells != nil || direction != nil {
            GeometryReader { proxy in
                ZStack(alignment: .bottom) {
                    CapsuleVeil(isShown: bells?.capsule != nil, isTall: bells?.capsule?.isPanelOpen ?? false)
                        // From the screen's bottom edge, under the tab bar.
                        .offset(y: proxy.safeAreaInsets.bottom)
                    GlassCapsuleStage(item: stageCapsule, isPanel: { $0.isPanelOpen }, fades: { $0.isDirection }) { capsule in
                        let width = proxy.size.width - 2 * TTSpace.s5
                        switch capsule {
                        case .bell(let capsule):
                            if let bells { alertCapsule(capsule, bells: bells, panelWidth: width) }
                        case .direction(let capsule):
                            if let direction { directionCapsule(capsule, look: direction, maxWidth: width) }
                        }
                    }
                    .padding(.bottom, TTSpace.s3)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
            }
        }
    }

    private func alertCapsule(_ capsule: AlertBellModel.Capsule, bells: AlertBellModel, panelWidth: CGFloat) -> some View {
        AlertCapsuleView(
            glyph: Self.glyph(capsule.kind),
            words: capsule.words(formatter, today: viewModel.today),
            action: capsule.actionKey.map { key in
                AlertCapsuleView.Action(title: LocalizedStringKey(key), feel: capsule.actionFeel) { act(on: capsule, bells: bells) }
            },
            panel: capsule.panelDays.map { days in
                AlertCapsuleView.Panel(
                    words: capsule.panelWords(formatter, today: viewModel.today),
                    days: days,
                    onToggle: { bells.toggleDay($0) },
                    onDone: { bells.closePanel() }
                )
            },
            panelWidth: panelWidth,
            reservesPanelSpace: true
        )
        // A finger on the capsule holds it.
        .simultaneousGesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in bells.holdCapsule(true) }
                .onEnded { _ in bells.holdCapsule(false) }
        )
    }

    /// Repeat, Undo, Try again, Turn on or Cancel.
    private func act(on capsule: AlertBellModel.Capsule, bells: AlertBellModel) {
        switch capsule.kind {
        case .on:
            bells.repeatTapped()
        case .off, .removed:
            Task { await bells.undo() }
        case .failed:
            Task { await bells.tryAgain() }
        case .notificationsOff:
            // Back with notifications on, the bell that was tapped turns on (TT-190).
            bells.turnOnInSettings()
            openURL(AlertBellModel.notificationSettingsURL)
        case .newTrain:
            bells.dismissCapsule()
        case .notificationsOn:
            break
        }
    }

    /// Each capsule's glyph: the filled bell, the outline, the exclamation mark or the crossed bell.
    static func glyph(_ kind: AlertBellModel.Capsule.Kind) -> CapsuleGlyph {
        kind.glyph
    }

    // MARK: Empty states

    /// "No direct trains on Sunday" with "Show Monday", and the trip planner footnote (`schedule-no-trains.png`).
    private func noTrains(title: String, message: String, showDay: String?) -> some View {
        VStack(spacing: TTSpace.s3) {
            EmptyStateCard(
                systemImage: "calendar",
                title: Text(verbatim: title),
                message: Text(verbatim: message),
                actionTitle: showDay.map { Text(verbatim: $0) },
                // "Show Monday" ticks as a day tap (`dayTapped(_:)`).
                feel: nil
            ) {
                Task { await viewModel.showNextDayWithTrains() }
            }
            Text("schedule.no_trains.footnote")
                .font(TTFont.footnote)
                .foregroundStyle(TTColor.inkSecondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, TTSpace.s3)
        }
        .padding(.horizontal, TTSpace.s5)
        .padding(.top, TTSpace.s6)
    }

    /// "No direct connection" with "Open GO trip planner" (`components.png`).
    /// The first timetable could not be downloaded (TT-206): never an empty timeline.
    private var timetableFailed: some View {
        EmptyStateCard(
            systemImage: "wifi.exclamationmark",
            title: "timetable.failed.title",
            message: "timetable.failed.body",
            actionTitle: "button.try_again"
        ) {
            Task { await viewModel.retry() }
        }
        .padding(.horizontal, TTSpace.s5)
        .padding(.top, TTSpace.s3)
        .accessibilityIdentifier("schedule.failed")
    }

    private var noConnection: some View {
        EmptyStateCard(
            systemImage: "exclamationmark.triangle",
            title: "schedule.no_connection.title",
            message: "schedule.no_connection.body",
            actionTitle: "schedule.no_connection.action"
        ) {
            openURL(ScheduleViewModel.tripPlannerURL)
        }
        .padding(.horizontal, TTSpace.s5)
        .padding(.top, TTSpace.s3)
    }
}

#Preview {
    NavigationStack {
        ScheduleView(viewModel: .fixtures(), stations: ScheduleDependencies.fixtures().stations)
    }
}

extension View {
    /// The system's soft fade where content scrolls under the floating tab bar (iOS 26 and later, D49).
    @ViewBuilder fileprivate func softBottomEdge() -> some View {
        if #available(iOS 26, *) {
            scrollEdgeEffectStyle(.soft, for: .bottom)
        } else {
            self
        }
    }
}

/// What Schedule's glass capsule shows (TT-234, D116): a bell's capsule, or Automatic direction's while no bell's is up.
private enum StageCapsule: Identifiable, Equatable {
    case bell(AlertBellModel.Capsule)
    case direction(DirectionCapsule)

    enum ID: Hashable {
        case bell(Int)
        case direction(Int)
    }

    var id: ID {
        switch self {
        case .bell(let capsule): .bell(capsule.id)
        case .direction(let capsule): .direction(capsule.id)
        }
    }

    var isPanelOpen: Bool {
        if case .bell(let capsule) = self { capsule.isPanelOpen } else { false }
    }

    var isDirection: Bool {
        if case .direction = self { true } else { false }
    }
}
