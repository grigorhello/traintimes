import SwiftUI

/// Trip details sheet (TT-118, TT-163; one layout for every train since TT-274, D142, the Trip details canvas's boards 1
/// to 10): on the canvas ground, a pinned header (line tile, line name, glass close button), then the top card
/// (`DepartureHeroCard`), the fact lines (Express, the accessible coach), the stops card on one rail, and at the foot the
/// floating bar: "I’m on board" with the My trains bell to its left in its window, else the wide My trains button.
/// Everything scrolls; the content ends above the bar. A Time changed alert shows its card alone in the short sheet.
struct TripDetailsView: View {
    let viewModel: TripDetailsViewModel
    /// Snapshots only: a long trip scrolled to its end, as the canvas's Trip-Details-End frame.
    var startsAtEnd = false
    /// Snapshots only: the stops card opened.
    var stopsOpen = false
    /// Closes the sheet where it is presented (RootView's router, TT-221), so Done and the chevron never depend on the
    /// environment's dismiss alone; nil in previews and snapshots, where `dismiss` closes it.
    var onClose: (() -> Void)?

    @Environment(\.timeFormatter) private var formatter
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.showsShareButton) private var showsShareButton
    /// The permission sheet before the first ride's iOS prompt (TT-172).
    @State private var showsIntro = false
    @State private var tick = 0
    /// The ride card as End ride or Done left it: it stays while the sheet closes, so the page does not show through for
    /// the length of the dismissal (TT-177).
    @State private var closingRide: RideDetails?
    /// The staged entrance has played: content that appears later cross-fades in at rest instead of arriving again.
    @State private var entranceSettled = false
    /// The stops card is open: every stop shows (TT-274).
    @State private var opensStops: Bool?
    /// The bottom control and the Time changed card as Remove or Pick a new train left them: they stay while the sheet
    /// closes, so "Add to My trains" does not show through for the length of the dismissal (TT-254).
    @State private var closingControl: MyTrainControl?
    @State private var closingChanged: TripAlertCard?

    // Canvas geometry (TT-274, the `.p6` boards).
    /// 15 pt under the 15 pt the grabber takes from the sheet's top edge.
    private static let headerTop: CGFloat = 30
    private static let headerHeight: CGFloat = 44
    private static let lineGap: CGFloat = 10
    /// Between the share button and the close button (TT-291, the Share my train canvas's boards 1 to 4).
    private static let headerButtonGap: CGFloat = 8
    private static let firstRow: CGFloat = 56
    private static let stopRow: CGFloat = 44
    /// A row whose time carries the struck scheduled one under it, or whose name "No step-free access" (TT-275).
    private static let lateRow: CGFloat = 56
    private static let skipRow: CGFloat = 36
    private static let markerColumn: CGFloat = 20
    private static let railWidth: CGFloat = 2
    private static let stopDot: CGFloat = 8
    private static let dotHalo: CGFloat = 3
    private static let skipDisc: CGFloat = 20
    private static let skipBolt: CGFloat = 12
    private static let skippedGlyph: CGFloat = 14
    private static let directionsButton: CGFloat = 32
    private static let directionsGlyph: CGFloat = 15
    private static let factGlyph: CGFloat = 16
    /// The "I’m on board" and My trains buttons.
    private static let buttonHeight: CGFloat = 56
    /// 16 + the 56 pt button + 24 pt above the sheet's bottom edge; 40 pt when there is no button.
    private static let bottomInsetWithButton: CGFloat = 96
    /// Ride mode keeps its own foot as built (TT-204): End ride or Done 52 pt tall, the content ending 92 pt above the edge.
    private static let rideButtonHeight: CGFloat = 52
    private static let rideBottomInset: CGFloat = 92
    private static let bottomInset: CGFloat = 40
    private static let buttonBottom: CGFloat = 24
    /// The capsule sits 10 pt above the bar (TT-192).
    private static let capsuleGap: CGFloat = 10
    /// A Time changed alert's sheet: the header and its card alone (the canvas's short sheet, 348 pt, TT-254).
    private static let changedDetents: Set<PresentationDetent> = [.height(348)]
    private static let fullDetents: Set<PresentationDetent> = [.large]
    private static let topFade: CGFloat = 16
    private static let bottomFade: CGFloat = 112
    private static let bottomFadeOpacity = 0.72

    var body: some View {
        // The ride's countdowns and the train on the rail follow the clock, as does the countdown before departure: the sheet
        // is drawn again each second while riding or live (TT-177).
        let _ = tick
        let ride = closingRide ?? viewModel.rideDetails(formatter)
        let details = viewModel.details(formatter)
        let hero = ride == nil ? viewModel.departureHero(formatter) : nil
        let changed = ride == nil ? closingChanged ?? viewModel.changedCard(formatter) : nil
        let control = ride == nil && changed == nil ? closingControl ?? viewModel.myTrainControl(formatter) : nil
        let showsOnBoard = ride == nil && changed == nil && viewModel.showsOnBoardButton
        let hasButton = ride != nil || showsOnBoard || control != nil
        ZStack(alignment: .bottom) {
            VStack(spacing: 0) {
                // Above the scroll view, so the close button's glass shadow is not cut off by the top fade (a hard edge in light).
                header(isRiding: ride != nil)
                    .zIndex(1)
                ScrollView {
                    Group {
                        if let ride {
                            RideContent(
                                ride: ride, risesIn: !viewModel.ridesInPlace, wishes: viewModel.onBoard?.wishes,
                                screen: viewModel.onBoard?.screen, engine: viewModel.onBoard?.engine,
                                onWrongTrains: { viewModel.wrongTrainTrains() },
                                onWrongFine: { viewModel.wrongTrainFine() }
                            )
                        } else if let changed {
                            changedCard(changed)
                                .stagedEntrance(rise: 12, on: TTMotion.card)
                        } else if let hero, let details {
                            page(hero: hero, details: details)
                        }
                    }
                    .environment(\.stagedEntranceSettled, entranceSettled)
                    .padding(.horizontal, TTSpace.s5)
                    .padding(.top, TTSpace.s4)
                    .padding(.bottom, ride != nil ? Self.rideBottomInset : hasButton ? Self.bottomInsetWithButton : Self.bottomInset)
                }
                .defaultScrollAnchor(startsAtEnd ? UnitPoint.bottom : nil)
                .overlay(alignment: .top) {
                    LinearGradient(colors: [TTColor.canvas, TTColor.canvas.opacity(0)], startPoint: .top, endPoint: .bottom)
                        .frame(height: Self.topFade)
                        .allowsHitTesting(false)
                }
                .sheet(isPresented: myTrainSheetShown) { myTrainSheet }
            }
            // Add to My trains refused while notifications are off (TT-294, D157).
            .notificationsOffSheet(viewModel.bells, source: .tripDetails)
            if let ride {
                bottomFade
                rideButton(ride)
            } else if showsOnBoard {
                bottomFade
                capsuleLayer(aboveButton: true)
                onBoardButtons(control: control)
            } else if let control {
                bottomFade
                capsuleLayer(aboveButton: true)
                wideButton(control)
                    .transition(.opacity)
            } else if changed != nil {
                // The card's refusals and failed saves, with no button under them.
                capsuleLayer(aboveButton: false)
            }
        }
        .animation(TTMotion.fade, value: control == nil)
        // The sheet's bottom edge is the screen's: the button sits 24 pt above it, over the home indicator's area.
        .ignoresSafeArea(.container, edges: .bottom)
        .background(TTColor.canvas)
        .task { await viewModel.run() }
        // A ride that started by itself on this train (TT-242, D120) takes the card's place at rest, as "I’m on board" does.
        .onChange(of: viewModel.isRiding) { _, isRiding in
            if isRiding { viewModel.adoptRide() }
        }
        // The train left My trains from elsewhere (the My trains tab, Schedule's bell): the My train sheet goes.
        .onChange(of: viewModel.alertRule == nil) { _, isGone in
            if isGone { viewModel.closeMyTrain() }
        }
        .task {
            // The longest beat (the last stop row) is still by about 0.7 s.
            try? await Task.sleep(for: .seconds(1))
            entranceSettled = true
        }
        // Back from the capsule's or the notifications sheet's Turn on with notifications on, the train is added (D72, D157).
        .task(id: scenePhase) {
            guard scenePhase == .active, let bells = viewModel.bells else { return }
            await bells.cameBack()
        }
        .task(id: viewModel.followsClock) {
            while viewModel.followsClock, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                viewModel.tick()
                tick &+= 1
            }
        }
        .sheet(isPresented: $showsIntro) {
            RideIntroSheet(
                onContinue: {
                    showsIntro = false
                    Task { await viewModel.startRide() }
                },
                onNotNow: { showsIntro = false }
            )
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(ride?.title ?? details?.title ?? "")
        .accessibilityIdentifier("sheet.tripDetails")
        .presentationDragIndicator(.visible)
        // A Time changed alert has no train to show: the short sheet (TT-254).
        .presentationDetents(changed != nil ? Self.changedDetents : Self.fullDetents)
        .presentationCornerRadius(TTRadius.sheet)
        .presentationBackground(TTColor.canvas)
    }

    // MARK: Header

    /// The line tile and its name in the Schedule header's style, and the glass close button flush with the margin.
    /// In ride mode (TT-204 review) the line name drops to 17 pt, so the state is the loudest line, and the close button is
    /// a chevron: it lowers the sheet and the ride goes on. The share button sits 8 pt before it while the train can be
    /// shared (TT-291, D160); where it is gone nothing else moves.
    private func header(isRiding: Bool) -> some View {
        HStack(spacing: Self.lineGap) {
            if let line = viewModel.route.line {
                LineTile(line: line)
                Text(verbatim: line.name)
                    .font(isRiding ? TTFont.headline : TTFont.lineName)
                    .tracking(isRiding ? -0.4 : -0.6)
                    .foregroundStyle(TTColor.ink)
                    .lineLimit(1)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("trip.title")
                    .tracksInterest("trip.line")
            }
            Spacer(minLength: 0)
            HStack(spacing: Self.headerButtonGap) {
                if showsShareButton, let train = viewModel.sharedTrain() {
                    GlassIconButton(systemName: "square.and.arrow.up", label: "button.share", tint: TTColor.ink) {
                        share(train)
                    }
                    .accessibilityIdentifier(isRiding ? "ride.share" : "trip.share")
                }
                GlassIconButton(systemName: isRiding ? "chevron.down" : "xmark", label: "button.close", tint: TTColor.ink) {
                    close()
                }
                .accessibilityIdentifier("trip.close")
            }
        }
        .frame(height: Self.headerHeight)
        .padding(.horizontal, TTSpace.s5)
        .padding(.top, Self.headerTop)
    }

    /// iOS's share sheet with the train's words and link; the button has played its Tap.
    private func share(_ train: SharedTrain) {
        viewModel.shareOpened(train)
        let model = viewModel
        ShareSheet.present(text: train.text(formatter), url: train.url) { completed in
            model.shareFinished(train, completed: completed)
        }
    }

    // MARK: The page (TT-274, D142)

    /// The top card, the fact lines and the stops card, arriving in three beats after the sheet (TT-167, D65). A late time
    /// or status that changes later cross-fades on `TTMotion.cross`.
    private func page(hero: DepartureHero, details: TripDetails) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            DepartureHeroCard(hero: hero)
                .stagedEntrance(rise: 12, on: TTMotion.card)
            if !details.isTrainCancelled {
                facts(details)
                    .padding(.horizontal, TTSpace.s5)
                    .padding(.vertical, 14)
                    .stagedEntrance(rise: 12, on: TTMotion.card, delay: TTMotion.stopDelay(1))
            } else {
                Spacer().frame(height: TTSpace.s3)
            }
            stopsCard(details)
                .stagedEntrance(rise: 12, on: TTMotion.card, delay: TTMotion.stopDelay(2))
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .animation(reduceMotion ? TTMotion.fade : TTMotion.cross, value: hero)
        .animation(reduceMotion ? TTMotion.fade : TTMotion.cross, value: details)
    }

    /// Two grey 13 pt lines between the cards, nothing boxed: the accent bolt and "Express" on an express train, then GO's
    /// bikes word (TT-275, D143), 16 pt after it; then the accessible coach (every GO train; GO's feed marks every trip
    /// accessible). The first line goes when it has neither.
    private func facts(_ details: TripDetails) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            if details.isExpress || details.bikes != nil {
                HStack(spacing: TTSpace.s4) {
                    if details.isExpress {
                        HStack(spacing: TTSpace.s2) {
                            Image(systemName: "bolt.fill")
                                .font(.system(size: 13, weight: .semibold))
                                .frame(width: Self.factGlyph, height: Self.factGlyph)
                                .accessibilityHidden(true)
                            Text("tag.express")
                        }
                        .foregroundStyle(TTColor.accent)
                        .tracksInterest("trip.express")
                    }
                    if let bikes = details.bikes, let words = details.bikesWords {
                        bikesFact(bikes, words: words)
                    }
                }
            }
            HStack(spacing: TTSpace.s2) {
                Image(systemName: "figure.roll")
                    .font(.system(size: 14, weight: .medium))
                    .frame(width: Self.factGlyph, height: Self.factGlyph)
                    .accessibilityHidden(true)
                Text("trip.accessible_coach")
            }
            .foregroundStyle(TTColor.inkSecondary)
            .tracksInterest("trip.accessibleCoach")
        }
        .font(TTFont.caption)
        .lineLimit(1)
        .minimumScaleFactor(0.85)
        .accessibilityElement(children: .combine)
    }

    /// A bicycle and "Bikes allowed", or the bicycle struck through (a 1.5 pt bar at −45°, haloed in the canvas so it cuts
    /// the glyph) and "No bikes".
    private func bikesFact(_ bikes: Trip.Bikes, words: String) -> some View {
        HStack(spacing: TTSpace.s2) {
            Image(systemName: "bicycle")
                .resizable()
                .scaledToFit()
                .fontWeight(.medium)
                .frame(width: Self.factGlyph, height: Self.factGlyph)
                .overlay {
                    if bikes == .notAllowed {
                        ZStack {
                            Capsule().fill(TTColor.canvas).frame(width: Self.factGlyph + 7, height: 4.5)
                            Capsule().fill(TTColor.inkSecondary).frame(width: Self.factGlyph + 4, height: 1.5)
                        }
                        .rotationEffect(.degrees(-45))
                    }
                }
                .accessibilityHidden(true)
            Text(verbatim: words)
        }
        .foregroundStyle(TTColor.inkSecondary)
        .tracksInterest("trip.bikes")
    }

    // MARK: Stops card

    /// The grey ride line, then every station on one rail: the origin with the Directions button after its name, the
    /// skipped stretches with the bolt on the rail, the fold from six stations, your stop with the pin. Times right-aligned,
    /// a late one in delay-ink over the scheduled one struck.
    private func stopsCard(_ details: TripDetails) -> some View {
        let open = opensStops ?? stopsOpen
        return VStack(alignment: .leading, spacing: 0) {
            Text(verbatim: details.rideLine)
                .font(TTFont.caption)
                .monospacedDigit()
                .foregroundStyle(TTColor.inkSecondary)
                .padding(.bottom, 2)
                .tracksInterest("trip.length")
            ForEach(details.rows(open: open)) { row in
                switch row {
                case .stop(let stop, let index):
                    stopRow(stop, index: index, details: details)
                        .transition(.opacity)
                case .skip(let skip):
                    skipRow(skip)
                        .transition(.opacity)
                case .fold(let words, let isOpen, let hasSkip):
                    foldRow(words: words, isOpen: isOpen, hasSkip: hasSkip, stops: details.stops.count)
                }
            }
        }
        .padding(.top, TTSpace.s4)
        .padding(.horizontal, TTSpace.s5)
        .padding(.bottom, TTSpace.s2)
        .ttSheetCard()
    }

    private func stopRow(_ stop: TripDetails.Stop, index: Int, details: TripDetails) -> some View {
        let isFirst = index == 0
        let isLast = index == details.stops.count - 1
        let isTall = stop.lacksStepFree || (stop.time.scheduled != nil && !details.isTrainCancelled)
        let height = isFirst ? Self.firstRow : (isTall ? Self.lateRow : Self.stopRow)
        return HStack(spacing: TTSpace.s3) {
            stopMarker(stop, isFirst: isFirst, isLast: isLast)
                .frame(width: Self.markerColumn)
                .frame(maxHeight: .infinity)
                .background { rail(top: !isFirst, bottom: !isLast) }
            VStack(alignment: .leading, spacing: 1) {
                if isFirst, details.showsDirections {
                    HStack(spacing: TTSpace.s2) {
                        stationName(stop, details: details)
                        directionsButton
                    }
                } else {
                    stationName(stop, details: details)
                }
                if stop.lacksStepFree {
                    Text("trip.no_step_free")
                        .font(TTFont.caption)
                        .foregroundStyle(TTColor.inkSecondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                }
            }
            Spacer(minLength: TTSpace.s2)
            stopTime(stop, details: details)
        }
        .frame(height: height)
        .contentShape(Rectangle())
        .tracksInterest(stop.lacksStepFree ? "trip.stepFree" : stop.time.scheduled == nil ? "trip.stop" : "trip.scheduled")
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("trip.stop.\(stop.id)")
    }

    private func stationName(_ stop: TripDetails.Stop, details: TripDetails) -> some View {
        Text(verbatim: stop.name)
            .font(stop.isEnd ? TTFont.headline : TTFont.body)
            .tracking(-0.4)
            .foregroundStyle(nameInk(stop, details: details))
            .lineLimit(1)
            .minimumScaleFactor(0.75)
    }

    private func nameInk(_ stop: TripDetails.Stop, details: TripDetails) -> Color {
        if stop.isSkipped || details.isTrainCancelled { return TTColor.inkTertiary }
        return details.hasDeparted ? TTColor.inkSecondary : TTColor.ink
    }

    /// The time; late, the expected one in delay-ink over the scheduled one struck in 13 pt grey. Cancelled or skipped:
    /// struck in ink-tertiary. Departed: grey.
    private func stopTime(_ stop: TripDetails.Stop, details: TripDetails) -> some View {
        let isStruck = stop.isSkipped || details.isTrainCancelled
        let ink: Color = isStruck ? TTColor.inkTertiary
            : details.hasDeparted ? TTColor.inkSecondary
            : stop.time.isLate ? TTColor.delayInk : TTColor.ink
        return VStack(alignment: .trailing, spacing: 1) {
            Text(verbatim: stop.time.value)
                .font(stop.isEnd ? TTFont.headline : TTFont.body)
                .tracking(-0.4)
                .monospacedDigit()
                .strikethrough(isStruck)
                .foregroundStyle(ink)
            if let scheduled = stop.time.scheduled, !isStruck {
                Text(verbatim: scheduled)
                    .font(TTFont.caption)
                    .monospacedDigit()
                    .strikethrough()
                    .foregroundStyle(TTColor.inkTertiary)
            }
        }
        .lineLimit(1)
        .fixedSize()
    }

    /// The origin ring, a dot with a surface halo over the rail, the destination pin; a skipped stop is a cross on a disc.
    @ViewBuilder private func stopMarker(_ stop: TripDetails.Stop, isFirst: Bool, isLast: Bool) -> some View {
        let size = RouteMarkers.Size.regular
        if stop.isSkipped {
            Image(systemName: "xmark")
                .font(.system(size: Self.skippedGlyph, weight: .semibold))
                .foregroundStyle(TTColor.cancelInk)
                .frame(width: Self.markerColumn, height: Self.markerColumn)
                .background(TTColor.surface, in: Circle())
                .accessibilityLabel(Text("status.stop_skipped"))
        } else if isFirst {
            Circle()
                .strokeBorder(TTColor.inkSecondary, lineWidth: size.ringStroke)
                .frame(width: size.ring, height: size.ring)
                .background(TTColor.surface, in: Circle())
                .padding(Self.dotHalo)
                .background(TTColor.surface, in: Circle())
                .accessibilityHidden(true)
        } else if isLast {
            RoutePin()
                .fill(TTColor.accent, style: FillStyle(eoFill: true))
                .frame(width: size.pin, height: size.pin)
                .background(TTColor.surface, in: Circle().inset(by: 3))
                .accessibilityHidden(true)
        } else {
            Circle()
                .fill(TTColor.controlBorder)
                .frame(width: Self.stopDot, height: Self.stopDot)
                .padding(Self.dotHalo)
                .background(TTColor.surface, in: Circle())
                .accessibilityHidden(true)
        }
    }

    /// The 2 pt rail down the marker column: from the row's middle up (`top`) and down (`bottom`), in the rail grey, or
    /// the accent along a skipped stretch, or dashed along the fold.
    private func rail(top: Bool, bottom: Bool, style: RailStyle = .plain) -> some View {
        VStack(spacing: 0) {
            railPiece(top, style: style)
            railPiece(bottom, style: style)
        }
        .frame(width: Self.railWidth)
        .accessibilityHidden(true)
    }

    private enum RailStyle { case plain, accent, dashed }

    @ViewBuilder private func railPiece(_ shows: Bool, style: RailStyle) -> some View {
        let grey = TTColor.controlBorder.opacity(0.38)
        if !shows {
            Color.clear
        } else {
            switch style {
            case .plain: Rectangle().fill(grey)
            case .accent: Rectangle().fill(TTColor.accent)
            case .dashed: RailLine().stroke(grey, style: StrokeStyle(lineWidth: Self.railWidth, dash: [3, 4]))
            }
        }
    }

    /// "Skips 4 stations": a 36 pt row with the accent rail and the bolt on a surface disc.
    private func skipRow(_ skip: TripDetails.Skip) -> some View {
        HStack(spacing: TTSpace.s3) {
            skipDisc
                .frame(width: Self.markerColumn)
                .frame(maxHeight: .infinity)
                .background { rail(top: true, bottom: true, style: .accent) }
            Text(verbatim: skip.words)
                .font(TTFont.caption)
                .foregroundStyle(TTColor.inkSecondary)
                .lineLimit(1)
            Spacer(minLength: 0)
        }
        .frame(height: Self.skipRow)
        .tracksInterest("trip.skips")
        .accessibilityElement(children: .combine)
    }

    private var skipDisc: some View {
        Image(systemName: "bolt.fill")
            .font(.system(size: Self.skipBolt, weight: .semibold))
            .foregroundStyle(TTColor.accent)
            .frame(width: Self.skipDisc, height: Self.skipDisc)
            .background(TTColor.surface, in: Circle())
            .accessibilityHidden(true)
    }

    /// "3 more stops" with a chevron, or "Hide stops" with it turned up: a tap opens or folds the list (Tick,
    /// `trip_stops_toggled`) on `TTMotion.grow`. A skipped stretch inside the fold puts its bolt on this row.
    private func foldRow(words: String, isOpen: Bool, hasSkip: Bool, stops: Int) -> some View {
        // `stopsToggled` ticks.
        Button(feel: nil) {
            let open = !isOpen
            viewModel.stopsToggled(open: open, stops: stops)
            withAnimation(reduceMotion ? TTMotion.fade : TTMotion.grow) { opensStops = open }
        } label: {
            HStack(spacing: TTSpace.s3) {
                Group {
                    if hasSkip { skipDisc } else { Color.clear }
                }
                .frame(width: Self.markerColumn)
                .frame(maxHeight: .infinity)
                .background { rail(top: true, bottom: true, style: .dashed) }
                Text(verbatim: words)
                    .font(TTFont.body)
                    .tracking(-0.4)
                    .foregroundStyle(TTColor.inkSecondary)
                    .lineLimit(1)
                Spacer(minLength: 0)
                Image(systemName: "chevron.down")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(TTColor.inkTertiary)
                    .rotationEffect(.degrees(isOpen ? 180 : 0))
                    .accessibilityHidden(true)
            }
            .frame(height: Self.stopRow)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("trip.stopsBetween")
    }

    /// Directions to the departure station (TT-188, D64): a 32 pt accent-tinted round button 8 pt after its name, no word.
    private var directionsButton: some View {
        Button(feel: .press) { viewModel.openDirections() } label: {
            Image(systemName: "arrow.triangle.turn.up.right.diamond.fill")
                .font(.system(size: Self.directionsGlyph, weight: .semibold))
                .foregroundStyle(TTColor.accent)
                .frame(width: Self.directionsButton, height: Self.directionsButton)
                .background(TTColor.accent.opacity(0.12), in: Circle())
                .contentShape(Circle())
        }
        .buttonStyle(DimOnPressStyle())
        .accessibilityLabel(Text("button.directions"))
        .accessibilityIdentifier("trip.directions")
        // With two or more maps apps and none kept, the first tap asks once (TT-276, D144).
        .confirmationDialog(
            Text("maps.question.title"),
            isPresented: Binding(
                get: { viewModel.mapsQuestion != nil },
                set: { if !$0 { viewModel.dismissMapsQuestion() } }
            ),
            titleVisibility: .visible,
            presenting: viewModel.mapsQuestion
        ) { apps in
            MapsAppButtons(apps: apps) { viewModel.chooseMaps($0) }
        } message: { _ in
            Text("maps.question.message")
        }
    }

    // MARK: Time changed (TT-254)

    private func changedCard(_ card: TripAlertCard) -> some View {
        TripAlertCardView(
            card: card,
            onRemove: {
                closingChanged = card
                viewModel.removeAlert()
            },
            onPickNewTrain: {
                closingChanged = card
                viewModel.pickNewTrain()
            }
        )
    }

    // MARK: My trains (TT-274, D142)

    /// The canvas's `.edge-bottom`: the content fades into the ground under the button, as under the tab bar.
    private var bottomFade: some View {
        LinearGradient(
            colors: [TTColor.canvas.opacity(0), TTColor.canvas.opacity(Self.bottomFadeOpacity)],
            startPoint: .top, endPoint: .bottom
        )
        .frame(height: Self.bottomFade)
        .allowsHitTesting(false)
    }

    /// The wide My trains button, alone at the foot outside "I’m on board"'s window.
    private func wideButton(_ control: MyTrainControl) -> some View {
        MyTrainButton(control: control, shakes: viewModel.bellShakes) { tapMyTrains(control, form: .button) }
            // Last, from 120 ms: it grows from 0.9 as it fades in (TT-167).
            .stagedEntrance(scale: 0.9, on: TTMotion.grow, delay: TTMotion.buttonDelay)
            .padding(.horizontal, TTSpace.s5)
            .padding(.bottom, Self.buttonBottom)
    }

    /// Add saves the train and opens the sheet; "In My trains" opens it.
    private func tapMyTrains(_ control: MyTrainControl, form: MyTrainForm) {
        if control.state == .add {
            Task { await viewModel.addToMyTrains(form: form) }
        } else {
            viewModel.openMyTrain(form: form)
        }
    }

    private var myTrainSheetShown: Binding<Bool> {
        Binding(
            get: { viewModel.isMyTrainSheetOpen },
            set: { if !$0 { viewModel.closeMyTrain() } }
        )
    }

    @ViewBuilder private var myTrainSheet: some View {
        if let sheet = viewModel.myTrainSheet(formatter) {
            MyTrainSheetView(
                sheet: sheet,
                onDay: { viewModel.tapMyTrainDay($0) },
                onDone: { viewModel.closeMyTrain() },
                onTurnOn: { Task { await viewModel.turnMyTrainOn() } },
                onRemove: {
                    closingControl = viewModel.myTrainControl(formatter)
                    viewModel.removeAlert()
                },
                onTurnOnNotifications: { openURL(AlertBellModel.notificationSettingsURL) }
            )
        }
    }

    // MARK: Capsule (TT-192)

    /// What the bottom control and the sheet cannot say, in D71's glass capsule 10 pt above the button, or 24 pt above the
    /// sheet's edge with no button (`aboveButton` false): "Notifications are off · Turn on" and "Couldn't … · Try again".
    /// The content fades under it.
    @ViewBuilder private func capsuleLayer(aboveButton: Bool) -> some View {
        if let bells = viewModel.bells {
            let capsule = viewModel.capsule
            let isPanelOpen = capsule?.isPanelOpen ?? false
            ZStack(alignment: .bottom) {
                if isPanelOpen {
                    Color.clear
                        .contentShape(Rectangle())
                        .onTapGesture { bells.closePanel() }
                        .simultaneousGesture(DragGesture(minimumDistance: 8).onChanged { _ in bells.closePanel() })
                }
                CapsuleVeil(isShown: capsule != nil, isTall: isPanelOpen)
                GeometryReader { proxy in
                    GlassCapsuleStage(item: capsule, isPanel: { $0.isPanelOpen }) { capsule in
                        sheetCapsule(capsule, bells: bells, panelWidth: proxy.size.width - 2 * TTSpace.s5)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
                }
                .padding(.bottom, aboveButton ? Self.buttonBottom + Self.buttonHeight + Self.capsuleGap : Self.buttonBottom)
            }
        }
    }

    private func sheetCapsule(_ capsule: AlertBellModel.Capsule, bells: AlertBellModel, panelWidth: CGFloat) -> some View {
        let today = ServiceDay(calendarDayContaining: viewModel.now)
        return AlertCapsuleView(
            glyph: capsule.kind.glyph,
            words: capsule.words(formatter, today: today),
            action: capsule.actionKey.map { key in
                AlertCapsuleView.Action(title: LocalizedStringKey(key), feel: capsule.actionFeel) {
                    switch capsule.kind {
                    case .failed:
                        Task { await bells.tryAgain() }
                    case .notificationsOff:
                        bells.turnOnInSettings()
                        openURL(AlertBellModel.notificationSettingsURL)
                    case .on, .off, .notificationsOn, .newTrain, .removed:
                        break
                    }
                }
            },
            panel: capsule.panelDays.map { days in
                AlertCapsuleView.Panel(
                    words: capsule.panelWords(formatter, today: today),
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

    // MARK: On board (TT-172)

    /// "I’m on board" with the 56 pt My trains bell 10 pt to its left (boards 1 and 2); "I’m on board" alone when the bell
    /// has nothing to offer (a train not in My trains that can no longer be added).
    private func onBoardButtons(control: MyTrainControl?) -> some View {
        HStack(spacing: 10) {
            if let control {
                MyTrainBell(control: control, shakes: viewModel.bellShakes) { tapMyTrains(control, form: .bell) }
            }
            // Rail joint when the ride starts (`startRide`); a tap that first opens the location sheet taps.
            Button(feel: viewModel.needsLocationIntro ? .press : nil) {
                if viewModel.needsLocationIntro {
                    showsIntro = true
                } else {
                    Task { await viewModel.startRide() }
                }
            } label: {
                Text("onboard.button")
                    .font(TTFont.headline)
                    .foregroundStyle(TTColor.onAccent)
                    .frame(maxWidth: .infinity)
                    .frame(height: Self.buttonHeight)
                    .ttGlass(tint: TTColor.accent, in: Capsule())
                    .contentShape(Capsule())
            }
            .buttonStyle(PressScaleStyle())
            .accessibilityIdentifier("trip.onboard")
        }
        // Arrives last, like the wide button it stands in for (TT-167).
        .stagedEntrance(scale: 0.9, on: TTMotion.grow, delay: TTMotion.buttonDelay)
        .padding(.horizontal, TTSpace.s5)
        .padding(.bottom, Self.buttonBottom)
    }

    /// The chevron or the close button, and End ride or Done after ending the ride.
    private func close() {
        if let onClose {
            onClose()
        } else {
            dismiss()
        }
    }

    /// End ride as plain ink-secondary text, so a stray thumb on a moving train does not reach for it (TT-204 review); Done
    /// at your stop, a filled accent capsule. Either one ends the ride (Done after the ride ended on its own ends nothing)
    /// and closes the sheet (TT-221: always). Not on it (TT-243, D120) stands in End ride's place, in the same text, for a
    /// ride's first 10 min after it started by itself: the ride ends and that train is left alone today.
    private func rideButton(_ ride: RideDetails) -> some View {
        // `endRide` and `notOnIt` tap.
        Button(feel: nil) {
            // Done says how the arrival wish left before the sheet's closing does (TT-223).
            if ride.wish != nil { viewModel.onBoard?.wishes.closed(.done) }
            closingRide = ride
            if ride.button == .notOnIt {
                viewModel.notOnIt()
            } else {
                viewModel.endRide()
            }
            close()
        } label: {
            let title = Text(ride.button.title)
                .font(TTFont.headline)
                .foregroundStyle(ride.isComplete ? TTColor.onAccent : TTColor.inkSecondary)
                .frame(maxWidth: .infinity)
                .frame(height: Self.rideButtonHeight)
            if ride.isComplete {
                // Still glass: the sheet is drawn again each second, and interactive glass tracks the touch on its own
                // (D59, D76), so it may not hand the tap to the button (TT-221).
                title.ttGlass(tint: TTColor.accent, in: Capsule(), interactive: false)
            } else {
                title
            }
        }
        .contentShape(Capsule())
        .buttonStyle(PressScaleStyle())
        .accessibilityIdentifier(ride.button == .notOnIt ? "trip.notOnIt" : "trip.endRide")
        .padding(.horizontal, TTSpace.s5)
        .padding(.bottom, Self.buttonBottom)
    }
}

/// A vertical line down the middle of its frame: the fold row's dashed rail.
private struct RailLine: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.midX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.midX, y: rect.maxY))
        return path
    }
}

/// The Directions button dims while pressed.
private struct DimOnPressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.opacity(configuration.isPressed ? 0.45 : 1)
    }
}

extension EnvironmentValues {
    /// The header's share button (TT-291, D160). Off in the unit test host, so the Trip details and ride snapshots drawn
    /// before it keep their references; `ShareSnapshotTests` turns it on.
    @Entry var showsShareButton: Bool = !UnitTestHost.isRunning
}

#Preview {
    Text(verbatim: "")
        .sheet(isPresented: .constant(true)) {
            if let repository = try? FixtureScheduleRepository(scenario: .delayed) {
                TripDetailsView(
                    viewModel: TripDetailsViewModel(
                        route: repository.route,
                        key: TripKey(serviceDay: repository.serviceDay, tripId: "LW-0732-20261105"),
                        repository: repository,
                        clock: FixedClock(now: repository.now),
                        hasAlert: true
                    )
                )
            }
        }
}
