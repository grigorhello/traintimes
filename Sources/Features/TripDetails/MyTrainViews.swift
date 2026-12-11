import SwiftUI

/// My trains at the foot of Trip details while "I’m on board" shows (TT-274, D142, the Trip details canvas's boards 1 and
/// 2): a 56 pt round button 10 pt to its left. In My trains: the accent `bell.fill`, with the bell's pop as it fills
/// (D62); not: the outline bell. A tap on the outline bell saves the train and opens the My train sheet; on the filled one
/// it opens the sheet.
struct MyTrainBell: View {
    let control: MyTrainControl
    var shakes = 0
    let action: () -> Void

    static let size: CGFloat = 56
    private static let glyph: CGFloat = 24

    var body: some View {
        AlertBellButton(
            face: control.state == .off ? .off : control.face, shakes: shakes, label: label, glyph: Self.glyph,
            target: Self.size, weight: .semibold, feel: control.tapFeel, action: action
        )
        .ttGlass(in: Circle())
        .accessibilityValue(Text(verbatim: control.value))
        .accessibilityIdentifier("trip.myTrains")
    }

    private var label: Text {
        control.state == .add ? Text("trip.my_trains.add") : Text("trip.my_trains.in")
    }
}

/// My trains as the one wide button at the foot of Trip details the rest of the time (TT-274, D142, board 3): "Add to My
/// trains" (the primary 56 pt capsule with the outline bell) while the train is not in My trains; once it is, a 52 pt grey
/// capsule with the accent `bell.fill`, "In My trains" and the seven 19 pt day circles (the day word for a one-day train);
/// switched off on the My trains tab, the outline bell and a grey "Off". The two forms cross-fade on `TTMotion.cross`.
struct MyTrainButton: View {
    let control: MyTrainControl
    var shakes = 0
    let action: () -> Void

    static let addHeight: CGFloat = 56
    static let savedHeight: CGFloat = 52
    private static let glyph: CGFloat = 20

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Button(feel: control.tapFeel, action: action) {
            ZStack {
                if control.state == .add {
                    add.transition(.opacity)
                } else {
                    saved.transition(.opacity)
                }
            }
            .animation(reduceMotion ? TTMotion.fade : TTMotion.cross, value: control.state == .add)
        }
        // Warms the haptic engine on touch-down, so Rail joint's first beat is not late (TT-214).
        .buttonStyle(WarmsHapticsPressStyle())
        .frame(height: Self.addHeight)
        .accessibilityLabel(control.state == .add ? Text("trip.my_trains.add") : Text("trip.my_trains.in"))
        .accessibilityValue(Text(verbatim: control.value))
        .accessibilityIdentifier("trip.myTrains")
    }

    private var add: some View {
        HStack(spacing: TTSpace.s2) {
            bell(tint: TTColor.onAccent)
            Text("trip.my_trains.add")
                .font(TTFont.headline)
                .tracking(-0.4)
                .lineLimit(1)
        }
        .foregroundStyle(TTColor.onAccent)
        .frame(maxWidth: .infinity)
        .frame(height: Self.addHeight)
        .ttGlass(tint: TTColor.accent, in: Capsule())
        .contentShape(Capsule())
    }

    private var saved: some View {
        HStack(spacing: 10) {
            bell(tint: nil)
            Text("trip.my_trains.in")
                .font(TTFont.headline)
                .tracking(-0.4)
                .foregroundStyle(TTColor.ink)
                .lineLimit(1)
            if control.state == .off {
                Text("alerts.days.off")
                    .font(TTFont.subhead)
                    .foregroundStyle(TTColor.inkSecondary)
            } else if let word = control.dayWord {
                Text(verbatim: word)
                    .font(TTFont.subhead)
                    .foregroundStyle(TTColor.inkSecondary)
                    .lineLimit(1)
            } else {
                MyTrainWeek(days: control.days)
                    .padding(.leading, TTSpace.s1)
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: Self.savedHeight)
        .background(Capsule().fill(TTColor.inkTertiary.opacity(0.12)))
        .background(Capsule().fill(TTColor.canvas))
        .contentShape(Capsule())
    }

    /// The bell with its pop as the train is saved, its tap left to the button.
    private func bell(tint: Color?) -> some View {
        AlertBellButton(
            face: control.state == .off ? .off : control.face, shakes: shakes, label: Text(verbatim: ""), glyph: Self.glyph,
            target: Self.glyph + 2, weight: .semibold, tint: tint
        ) {}
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// The seven 19 pt day circles on the wide button: M T W T F S S, accent with the letter in on-accent on a repeat day, grey
/// on the others. Each fills on `TTMotion.cross` as the sheet changes it.
struct MyTrainWeek: View {
    let days: [MyTrainDay]

    private static let circle: CGFloat = 19

    var body: some View {
        HStack(spacing: 3) {
            ForEach(days) { day in
                Text(verbatim: day.letter)
                    .font(TTFont.dayMark)
                    .foregroundStyle(day.isOn ? TTColor.onAccent : TTColor.inkTertiary)
                    .frame(width: Self.circle, height: Self.circle)
                    .background(Circle().fill(day.isOn ? TTColor.accent : TTColor.inkTertiary.opacity(0.14)))
                    .animation(TTMotion.cross, value: day.isOn)
            }
        }
        .accessibilityHidden(true)
    }
}

/// The My train sheet (TT-274, D142, boards 4 and 5): "My train" and the train's time and route, the seven 42 pt day
/// circles (a tap saves at once), what the rider gets in three lines with accent glyphs (the heads-up alone while Settings ›
/// Lock Screen card is off; `NotificationsOffCard` in their place while iOS notifications are off), Done (or Turn on for a
/// train switched off on the My trains tab), and Remove from My trains as a grey capsule in cancel ink. A system sheet at
/// the height of its content, on the canvas ground.
struct MyTrainSheetView: View {
    let sheet: MyTrainSheet
    let onDay: (Int) -> Void
    let onDone: () -> Void
    let onTurnOn: () -> Void
    let onRemove: () -> Void
    let onTurnOnNotifications: () -> Void

    @State private var height: CGFloat = 430

    private static let circle: CGFloat = 42
    private static let glyph: CGFloat = 20
    private static let glyphColumn: CGFloat = 24
    private static let doneHeight: CGFloat = 56
    private static let removeHeight: CGFloat = 52

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("trip.my_train.title")
                .font(TTFont.introSheetTitle)
                .tracking(-0.5)
                .foregroundStyle(TTColor.ink)
                .accessibilityAddTraits(.isHeader)
            Text(verbatim: sheet.subtitle)
                .font(TTFont.caption)
                .monospacedDigit()
                .foregroundStyle(TTColor.inkSecondary)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .padding(.top, 2)
            days
                .padding(.vertical, 22)
            if sheet.notificationsOff {
                NotificationsOffCard(
                    line: AlertsViewModel.offLine(count: 1), cardID: "trip.myTrain.notificationsOff",
                    buttonID: "trip.myTrain.turnOnInSettings", onTurnOn: onTurnOnNotifications
                )
                .padding(.bottom, 26)
            } else {
                lines
                    .padding(.bottom, 26)
            }
            // Turn on plays Rail joint when it lands; Done taps.
            Button(feel: sheet.isOff ? nil : .press, action: sheet.isOff ? onTurnOn : onDone) {
                Text(sheet.isOff ? "trip.my_train.turn_on" : "button.done")
                    .frame(maxWidth: .infinity, minHeight: Self.doneHeight)
            }
            .buttonStyle(.ttGlassPrimary)
            .accessibilityIdentifier(sheet.isOff ? "trip.myTrain.turnOn" : "trip.myTrain.done")
            // Remove plays the model's Drop.
            Button(feel: nil, action: onRemove) {
                Text("trip.my_train.remove")
                    .font(TTFont.headline)
                    .tracking(-0.4)
                    .foregroundStyle(TTColor.cancelInk)
                    .frame(maxWidth: .infinity, minHeight: Self.removeHeight)
                    .background(Capsule().fill(TTColor.inkTertiary.opacity(0.12)))
                    .contentShape(Capsule())
            }
            .buttonStyle(PressScaleStyle())
            .padding(.top, 10)
            .accessibilityIdentifier("trip.myTrain.remove")
        }
        .padding(.horizontal, TTSpace.s5)
        .padding(.top, 30)
        .padding(.bottom, TTSpace.s4)
        .frame(maxWidth: .infinity, alignment: .top)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationCornerRadius(TTRadius.sheet)
        .presentationBackground(TTColor.canvas)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("trip.myTrain.sheet")
    }

    private var days: some View {
        HStack(spacing: 0) {
            ForEach(sheet.days) { day in
                if day.id > 1 { Spacer(minLength: 0) }
                MyTrainDayCircle(day: day, isOff: sheet.isOff, size: Self.circle) { onDay(day.id) }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("trip.myTrain.days")
    }

    private var lines: some View {
        VStack(alignment: .leading, spacing: TTSpace.s3) {
            ForEach(sheet.lines, id: \.self) { line in
                HStack(alignment: .top, spacing: 10) {
                    // 24 pt wide: the buzz's phone with its waves is wider than the lock and the bell.
                    Image(systemName: Self.symbol(line))
                        .font(.system(size: 17, weight: .medium))
                        .foregroundStyle(TTColor.accent)
                        .frame(width: Self.glyphColumn, height: Self.glyph)
                        .accessibilityHidden(true)
                    Text(Self.words(line))
                        .font(TTFont.subhead)
                        .tracking(-0.2)
                        .foregroundStyle(TTColor.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }

    private static func symbol(_ line: MyTrainSheet.Line) -> String {
        switch line {
        case .lockScreen: "lock"
        case .headsUp: "bell"
        case .buzz: "iphone.radiowaves.left.and.right"
        }
    }

    private static func words(_ line: MyTrainSheet.Line) -> LocalizedStringKey {
        switch line {
        case .lockScreen: "trip.my_train.lock_screen"
        case .headsUp: "trip.my_train.heads_up"
        case .buzz: "trip.my_train.buzz"
        }
    }
}

/// One of the sheet's 42 pt day circles: accent with the letter in on-accent on a repeat day, grey with the letter in
/// ink-secondary otherwise. Lit by a tap it presses in from 0.92 on `TTMotion.tilePressCurve`, as the day tiles do; the
/// colour fills in 120 ms and fades in 150 ms. Switched off, every circle is grey and takes no tap.
private struct MyTrainDayCircle: View {
    let day: MyTrainDay
    let isOff: Bool
    let size: CGFloat
    let action: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var presses = 0

    var body: some View {
        // `tapMyTrainDay` ticks.
        Button(feel: nil, action: action) {
            Text(verbatim: day.letter)
                .font(TTFont.headline)
                .foregroundStyle(letter)
                .frame(width: size, height: size)
                .background(Circle().fill(fill))
                .animation(.easeOut(duration: day.isOn ? 0.12 : 0.15), value: day.isOn)
                .contentShape(Circle())
        }
        .buttonStyle(CircleStyle())
        .disabled(isOff)
        .keyframeAnimator(initialValue: 1.0, trigger: presses) { content, scale in
            content.scaleEffect(scale)
        } keyframes: { _ in
            MoveKeyframe(0.92)
            SpringKeyframe(1.0, duration: 0.5, spring: TTMotion.tilePressCurve.spring)
        }
        .onChange(of: day.isOn) { _, isOn in
            if isOn, !reduceMotion { presses += 1 }
        }
        .accessibilityLabel(Text(verbatim: day.name))
        .accessibilityAddTraits(day.isOn ? .isSelected : [])
        .accessibilityIdentifier("trip.myTrain.day.\(day.id)")
    }

    private var fill: Color {
        guard day.isOn else { return TTColor.inkTertiary.opacity(0.14) }
        return isOff ? TTColor.inkTertiary.opacity(0.6) : TTColor.accent
    }

    private var letter: Color {
        guard day.isOn else { return TTColor.inkSecondary }
        return isOff ? TTColor.surface : TTColor.onAccent
    }
}

/// A circle is drawn the same pressed or not: its fill and press are its feedback.
private struct CircleStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
    }
}
