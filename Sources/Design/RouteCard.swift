import SwiftUI

/// The route card (D48), drawn like a maps route box: a ring for the origin, dots, a pin for the destination, the two
/// stations split by a hairline, and the swap button to the right. No "From"/"To" words: the markers say which is which.
/// Schedule shows it as its header and the route form uses it for its fields. A tap on a station row makes that row the
/// search field and the swap button turns into the X that cancels (TT-161, D54). While one is open the suggestions
/// hang right under the card as one surface with it, so the card squares off its bottom corners. The swap button plays
/// `SwapMotion` (TT-165, D59): the names trade rows, the arrows turn, the rail lights up. A turn nobody tapped (Automatic
/// direction, TT-235, D116) plays the same motion in its calm form from the model's `Turn`, and the From marker is then
/// the location arrow (`marksFrom`).
struct RouteCard: View {
    enum Stop {
        case from, to
    }

    /// A turn the route made without the swap button (TT-235, D116): by itself, by the capsule's Undo or by its Switch.
    /// The model publishes one with each such turn and the card plays the calm swap from it: the names as they stood
    /// trade rows from `start`.
    struct Turn: Equatable, Sendable {
        /// Counts the turns, so two turns between the same names are two tokens.
        let id: Int
        /// The names before the turn.
        let from: String?
        let to: String?
        /// When the names start to trade. Nil while the launch splash still covers the card: it then draws the old order
        /// at rest, and the model sets the moment once the splash has gone.
        var start: Date?
    }

    /// The row that is the search field while the picker is open.
    struct Picking {
        let stop: Stop
        /// What the rider typed.
        let query: String
        /// The current station, shown as a grey hint that the first keystroke replaces; nil on first use, which starts on the
        /// placeholder.
        let current: String?
        let cancelID: String
        let onQuery: (String) -> Void
        let onSubmit: () -> Void
        let onCancel: () -> Void
    }

    let from: String?
    let to: String?
    /// Shown in ink-tertiary while a station is not chosen yet.
    var fromPlaceholder: LocalizedStringKey = "route.choose_from"
    var toPlaceholder: LocalizedStringKey = "route.choose_to"
    let fromID: String
    let toID: String
    /// A tap on a station row: the picker for that field. Also on the other row while one is open.
    let onTap: (Stop) -> Void
    /// Set while the picker is open.
    var picking: Picking?
    var canSwap = true
    let swapID: String
    let onSwap: () -> Void
    /// Set on the first launch's station step (TT-206): the corner button is the X, which goes back, with the station list
    /// hanging under the card while no row is a search field.
    var onClose: (() -> Void)?
    /// The last turn the route made without the swap button (TT-235, D116), nil where no motion plays: the calm swap is
    /// drawn from it while it is fresh. Under Reduce Motion nothing moves and the names cross-fade (`NameCrossfade`).
    var turn: Turn?
    /// The From marker is the location arrow, not the ring (TT-235, D116): the app turned the route from the rider's
    /// place in this visit. During the calm swap the ring gives way to it from 310 ms.
    var marksFrom = false
    /// The swap button carries AUTO under its arrows (TT-265, D135): the app turns the route by itself. Not while the X
    /// shows.
    var autoMark = false
    /// Bumped when the first turn's mark lands: AUTO pops in on `TTMotion.popCurve`.
    var autoMarkPops = 0

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.displayScale) private var displayScale
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.swapFrozenAt) private var frozenAt
    @Environment(\.swapFrozenCalm) private var frozenCalm
    /// The swap motion in progress, nil at rest.
    @State private var swap = SwapRun()
    /// The turn whose calm swap is playing, by its id: the timeline runs meanwhile.
    @State private var turnRun: Int?
    /// Counts the picker opening or closing; the timeline runs for a moment after each (`morphRuns`).
    @State private var morphs = 0
    /// The timeline also runs while the swap arrows and the X trade places, so nothing inside the card waits on a paused
    /// timeline to be redrawn: the turn caught up in jumps 0.9 s and 1.7 s after the tap (TT-196).
    @State private var morphRuns = false

    /// Canvas `.rrow`: 48 pt per station.
    static let rowHeight: CGFloat = 48
    /// How far a long name (Brampton Innovation District GO) may shrink to stay on one line.
    private static let nameMinimumScale: CGFloat = 0.75
    /// Canvas `.rcard`: a 20 pt marker column.
    private static let markerColumn: CGFloat = 20
    /// The raised pill reaches this far past a name on each side (canvas `.stn-in`), and the names column is clipped there.
    private static let pillInset: CGFloat = 8
    private static let pillRadius: CGFloat = 10

    var body: some View {
        // Paused (no frames) unless a swap is playing; the poses come from the clock, not from SwiftUI animations.
        TimelineView(.animation(paused: swap.start == nil && !morphRuns && turnRun == nil)) { context in
            card(pose: pose(at: context.date))
        }
        // A turn nobody tapped: the timeline runs until its calm swap is over. The poses come straight from the token, so
        // the frame before this runs already shows the names where they stood.
        .onChange(of: turn, initial: true) { _, turn in
            let left = turn?.start.map { $0.timeIntervalSinceNow + SwapMotion.duration } ?? 0
            guard !reduceMotion, let turn, left > 0 else {
                turnRun = nil
                return
            }
            turnRun = turn.id
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(left))
                // A newer turn has its own run.
                if turnRun == turn.id { turnRun = nil }
            }
        }
        .onChange(of: showsClose) {
            morphs += 1
            let run = morphs
            morphRuns = true
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(0.8))
                if morphs == run { morphRuns = false }
            }
        }
    }

    private func card(pose: SwapMotion.Pose) -> some View {
        // While a station is being picked the suggestions hang right under the card, so it squares off its bottom corners.
        Card(padding: 0, joinsBelow: showsClose) {
            HStack(spacing: TTSpace.s3) {
                // The ring centred on the first row; the pin lands centred on the second.
                RouteMarkers(dotLights: pose.dotLights, pinScale: pose.pinScale, here: marksFrom ? pose.marker : 0)
                    // Outside a calm swap (Undo, the route changed by hand, Reduce Motion) the arrow and the ring cross-fade.
                    .animation(TTMotion.fade, value: marksFrom)
                    .padding(.top, (Self.rowHeight - RouteMarkers.Size.regular.ring) / 2)
                    .frame(width: Self.markerColumn, height: 2 * Self.rowHeight, alignment: .top)
                // The names stay inside their column (and the pill's 8 pt inset), so a name arcing sideways never covers the
                // rail. The one moving up is drawn in front.
                VStack(spacing: 0) {
                    row(.from, station: from, placeholder: fromPlaceholder, id: fromID, pose: pose.from).zIndex(2)
                    hairline
                    row(.to, station: to, placeholder: toPlaceholder, id: toID, pose: pose.to).zIndex(1)
                }
                .padding(.horizontal, Self.pillInset)
                .clipped()
                .padding(.horizontal, -Self.pillInset)
                cornerButton(pose: pose)
            }
            .padding(.leading, TTSpace.s4)
            .padding(.trailing, TTSpace.s2)
        }
        // The corners and the button's glyph move together with the list opening or closing below (D54).
        .animation(PickerMotion.animation(opening: showsClose), value: showsClose)
    }

    /// The corner button is the X: while a station is picked, or on the first launch's station step.
    private var showsClose: Bool { picking != nil || onClose != nil }

    // MARK: Swap button and X (TT-196)

    /// The swap button, which is the X while a station is picked. One glass disc stays in place and only its glyph turns
    /// (D54's timings): the arrows leave to +90° at half size, the X comes in from -135°, and back. Swapping two glass
    /// buttons, the old one turning out and a new interactive one turning in, ran slow and broken on the phone: glass
    /// animates appearing and going away and eases its own content on a spring of its own (D59).
    private func cornerButton(pose: SwapMotion.Pose) -> some View {
        let isEnabled = showsClose || canSwap
        let label: LocalizedStringKey = showsClose ? "button.cancel" : "route.swap"
        // The X taps; Swap taps in its model as the names reach their rows (`HapticMoment.swap`).
        return Button(feel: showsClose ? .press : nil) {
            if let picking {
                picking.onCancel()
            } else if let onClose {
                onClose()
            } else {
                tapSwap()
            }
        } label: {
            Color.clear
                .frame(width: TTSize.targetMin, height: TTSize.targetMin)
                .ttGlass(in: Circle(), interactive: false)
                .overlay {
                    ZStack {
                        if showsClose {
                            cornerGlyph("xmark", tint: TTColor.ink, isEnabled: true)
                                .transition(.pickerCancelButton)
                        } else {
                            ZStack {
                                cornerGlyph("arrow.up.arrow.down", tint: TTColor.accent, isEnabled: isEnabled)
                                    .rotationEffect(.degrees(pose.arrowDegrees))
                                    // The angle comes from the clock: the press's ease must not catch it on the frame the tap lifts.
                                    .transaction { $0.animation = nil }
                                    // Room for AUTO under them (board 26): a little smaller and 5 pt higher.
                                    .scaleEffect(autoMark ? Self.autoArrowScale : 1)
                                    .offset(y: autoMark ? -5 : 0)
                                autoLabel
                            }
                            .animation(.easeOut(duration: 0.2), value: autoMark)
                            .transition(.pickerSwapButton)
                        }
                    }
                }
                .contentShape(Circle())
        }
        .buttonStyle(PressScaleStyle())
        .disabled(!isEnabled)
        .scaleEffect(pose.buttonScale)
        .accessibilityLabel(Text(label))
        .accessibilityValue(autoMark && !showsClose ? Text("route.swap.auto") : Text(verbatim: ""))
        .accessibilityIdentifier(picking?.cancelID ?? swapID)
    }

    private static let autoArrowScale: CGFloat = 0.86

    /// "AUTO" in the accent, 6 pt above the disc's bottom; it pops in when the first turn earns it.
    private var autoLabel: some View {
        Text("route.swap.auto")
            .font(TTFont.autoMark)
            .tracking(0.5)
            .foregroundStyle(TTColor.accent)
            .fixedSize()
            .keyframeAnimator(initialValue: 1.0, trigger: autoMarkPops) { content, scale in
                content.scaleEffect(scale)
            } keyframes: { _ in
                MoveKeyframe(0)
                SpringKeyframe(1.0, duration: 0.45, spring: TTMotion.popCurve.spring)
            }
            .frame(maxHeight: .infinity, alignment: .bottom)
            .padding(.bottom, 6)
            .opacity(autoMark ? 1 : 0)
            .accessibilityHidden(true)
    }

    private func cornerGlyph(_ systemName: String, tint: Color, isEnabled: Bool) -> some View {
        Image(systemName: systemName)
            .font(.system(size: TTSize.iconButtonGlyph, weight: .semibold))
            .foregroundStyle(isEnabled ? tint : TTColor.inkTertiary)
            .opacity(isEnabled ? 1 : 0.55)
    }

    // MARK: Swap motion (TT-165, D59)

    /// A row and its hairline: how far a name travels to take the other's place.
    private var rowStep: CGFloat { Self.rowHeight + 1 / max(displayScale, 1) }

    /// The tap: the motion starts, then the route is swapped (the card only shows the names traded once the data says so, so
    /// the order does not matter). A tap during a motion carries on from where it is. Reduce Motion plays none of it: the
    /// names cross-fade (`NameCrossfade`).
    private func tapSwap() {
        if !reduceMotion {
            let now = Date()
            var carry = SwapMotion.Carry()
            if let start = swap.start {
                carry = SwapMotion.carry(at: now.timeIntervalSince(start), step: rowStep, from: swap.carry)
            } else if let start = playingTurn?.start {
                // A tap during a turn's calm swap carries on from where that is.
                carry = SwapMotion.carry(at: now.timeIntervalSince(start), step: rowStep, calm: true)
            }
            swap = SwapRun(start: now, from: from, to: to, carry: carry)
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(SwapMotion.duration))
                // A newer tap has its own run.
                if swap.start == now { swap = SwapRun() }
            }
        }
        onSwap()
    }

    /// The model's turn while the card shows the names it turned to and motion plays: its calm swap is drawn from it.
    private var playingTurn: Turn? {
        guard !reduceMotion, let turn, turn.from == to, turn.to == from else { return nil }
        return turn
    }

    private func pose(at date: Date) -> SwapMotion.Pose {
        guard picking == nil else { return SwapMotion.rest }
        if let frozenAt { return SwapMotion.pose(at: frozenAt, step: rowStep, calm: frozenCalm) }
        guard let start = swap.start else {
            guard let turn = playingTurn else { return SwapMotion.rest }
            // Held under the launch splash: the old order at rest, which is the calm swap's first frame. A start still to
            // come (the splash's fade) is drawn the same way, and a turn long over is at rest. Before the timeline runs
            // (the frame the token arrives in) its date may be an old one, so the moment is read from the clock.
            let moment = turnRun == nil ? Date() : date
            return SwapMotion.pose(at: turn.start.map { moment.timeIntervalSince($0) } ?? 0, step: rowStep, calm: true)
        }
        var pose = SwapMotion.pose(at: date.timeIntervalSince(start), step: rowStep, carry: swap.carry)
        // Until the card shows the stations the other way round than at the tap (Schedule swaps a moment later, in a task),
        // each name stays where the tap found it: at rest, or mid-flight on a second tap (the carry, read back).
        if from != swap.to || to != swap.from {
            pose.from = swap.carry.to
            pose.to = swap.carry.from
        }
        return pose
    }

    /// The station as a button read as its field name and station, or the search field while it is the active row.
    @ViewBuilder
    private func row(
        _ stop: Stop, station: String?, placeholder: LocalizedStringKey, id: String, pose: SwapMotion.NamePose
    ) -> some View {
        if let picking, picking.stop == stop {
            let placeholderKey: String.LocalizationValue = stop == .from ? "route.choose_from" : "route.choose_to"
            StationField(
                text: picking.query,
                placeholder: String(localized: placeholderKey),
                current: picking.current,
                identifier: id,
                onChange: picking.onQuery,
                onSubmit: picking.onSubmit
            )
            .frame(maxWidth: .infinity, minHeight: Self.rowHeight, maxHeight: Self.rowHeight, alignment: .leading)
        } else {
            let field: LocalizedStringKey = stop == .from ? "route.from" : "route.to"
            Button(feel: .press) { onTap(stop) } label: {
                name(station, placeholder: placeholder, pose: pose)
                    .modifier(NameCrossfade(isOn: reduceMotion, key: station))
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(field))
            .accessibilityValue(station.map { Text(verbatim: $0) } ?? Text(placeholder))
            .accessibilityIdentifier(id)
        }
    }

    /// The station in headline, or the placeholder in body ink-tertiary, on one line. While it trades rows it is moved,
    /// pushed aside and enlarged about its own centre, on a raised pill; the row (and its tap target) stays put.
    private func name(_ station: String?, placeholder: LocalizedStringKey, pose: SwapMotion.NamePose) -> some View {
        Group {
            if let station {
                Text(verbatim: station)
                    .font(TTFont.headline)
                    .foregroundStyle(TTColor.ink)
            } else {
                Text(placeholder)
                    .font(TTFont.body)
                    .foregroundStyle(TTColor.inkTertiary)
            }
        }
        .lineLimit(1)
        .minimumScaleFactor(Self.nameMinimumScale)
        .background {
            if pose.pill > 0 {
                RoundedRectangle(cornerRadius: Self.pillRadius)
                    .fill(TTColor.surfaceRaised)
                    .shadow(color: colorScheme == .dark ? .black.opacity(0.5) : TTColor.ink.opacity(0.14), radius: 7, x: 0, y: 6)
                    .opacity(pose.pill)
                    .padding(EdgeInsets(top: -2, leading: -Self.pillInset, bottom: -2, trailing: -Self.pillInset))
            }
        }
        .scaleEffect(pose.scale)
        .offset(x: pose.x, y: pose.y)
        .frame(maxWidth: .infinity, minHeight: Self.rowHeight, maxHeight: Self.rowHeight, alignment: .leading)
    }

    private var hairline: some View {
        Divider().overlay(TTColor.hairline)
    }
}

/// A swap in progress in one route card: when its button was tapped, the stations at that moment, and what it carries over
/// from a motion that tap interrupted.
private struct SwapRun: Equatable {
    var start: Date?
    var from: String?
    var to: String?
    var carry = SwapMotion.Carry()
}

/// Reduce Motion: a station name that changes cross-fades on `TTMotion.fade` and does not move.
private struct NameCrossfade: ViewModifier {
    let isOn: Bool
    let key: String?

    func body(content: Content) -> some View {
        if isOn {
            ZStack { content.id(key).transition(.opacity) }
                .animation(TTMotion.fade, value: key)
        } else {
            content
        }
    }
}

/// The ring, dots and pin down the left of a route (D48): full size in the route card, mini in the Recent rows.
struct RouteMarkers: View {
    enum Size {
        case regular, mini

        var ring: CGFloat { self == .regular ? 12 : 10 }
        var ringStroke: CGFloat { self == .regular ? 2.5 : 2 }
        var dot: CGFloat { self == .regular ? 3 : 2 }
        var dots: Int { self == .regular ? 3 : 2 }
        var gap: CGFloat { self == .regular ? 6 : 3 }
        var pin: CGFloat { self == .regular ? 20 : 14 }
        /// The location arrow that takes the ring's place (TT-235): 16 pt on the canvas, centred on the ring.
        var arrow: CGFloat { 16 }
    }

    var size: Size = .regular
    /// The swap motion (TT-165): how lit each dot is (0 to 1: accent and 1.8 times its size) and how big the pin is, scaled
    /// from near its tip. At rest: none lit, 1.
    var dotLights: [Double] = []
    var pinScale: CGFloat = 1
    /// How far the ring has given way to the accent location arrow (TT-235, D116), 0 to 1: the app turned the route to
    /// leave from the rider's place. The route card's marker only; no rings around it (D80: Now keeps the only rings).
    var here = 0.0

    var body: some View {
        VStack(spacing: size.gap) {
            Circle()
                .strokeBorder(TTColor.inkSecondary, lineWidth: size.ringStroke)
                .opacity(1 - here)
                .frame(width: size.ring, height: size.ring)
                .overlay {
                    if here > 0 {
                        Image(systemName: "location.fill")
                            .resizable()
                            .scaledToFit()
                            .foregroundStyle(TTColor.accent)
                            .frame(width: size.arrow, height: size.arrow)
                            .opacity(here)
                    }
                }
            ForEach(0..<size.dots, id: \.self) { index in
                let light = index < dotLights.count ? dotLights[index] : 0
                Circle()
                    .fill(TTColor.inkTertiary)
                    .overlay { Circle().fill(TTColor.accent).opacity(light) }
                    .frame(width: size.dot, height: size.dot)
                    .scaleEffect(1 + 0.8 * light)
            }
            RoutePin()
                .fill(TTColor.accent, style: FillStyle(eoFill: true))
                .frame(width: size.pin, height: size.pin)
                .scaleEffect(pinScale, anchor: UnitPoint(x: 0.5, y: 0.9))
        }
        .accessibilityHidden(true)
    }
}

/// The destination pin with its hole, from the canvas SVG (24 pt view box).
struct RoutePin: Shape {
    func path(in rect: CGRect) -> Path {
        let scale = min(rect.width, rect.height) / 24
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            CGPoint(x: rect.minX + x * scale, y: rect.minY + y * scale)
        }
        var path = Path()
        path.move(to: point(12, 22.5))
        path.addCurve(to: point(19.5, 9.8), control1: point(12, 22.5), control2: point(19.5, 15.9))
        // Over the top, right to left.
        path.addRelativeArc(center: point(12, 9.8), radius: 7.5 * scale, startAngle: .degrees(0), delta: .degrees(-180))
        path.addCurve(to: point(12, 22.5), control1: point(4.5, 15.9), control2: point(12, 22.5))
        path.closeSubpath()
        // The hole, cut out by the even-odd fill.
        path.addEllipse(in: CGRect(origin: point(12 - 2.8, 9.8 - 2.8), size: CGSize(width: 5.6 * scale, height: 5.6 * scale)))
        return path
    }
}
