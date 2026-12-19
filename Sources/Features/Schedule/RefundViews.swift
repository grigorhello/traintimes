import SwiftUI
import UIKit

extension EnvironmentValues {
    /// The money back reminder (TT-289, D155), from `RootView`; nil in previews and snapshots of Schedule alone.
    @Entry var lateRides: LateRides? = nil
}

/// The money back strip's words (TT-289, D155, Live view board 63): "Arrived 18 min late" and "GO may refund your 5:13 PM
/// trip yesterday." (today, yesterday, else "on Tue, Dec 15").
struct RefundStrip: Equatable {
    let title: String
    let line: String

    init(_ ride: LateRide, now: Date, formatter: any TimeFormatting) {
        title = String(format: String(localized: "refund.strip.title"), TimeFormatter.duration(minutes: ride.minutesLate))
        line = String(
            format: String(localized: "refund.strip.line"), formatter.time(ride.departs), Self.dayWord(ride.day, now: now)
        )
    }

    /// "today", "yesterday", else "on Tue, Dec 15".
    static func dayWord(_ day: ServiceDay, now: Date) -> String {
        switch day.days(to: ServiceDay(calendarDayContaining: now)) {
        case 0: String(localized: "refund.day.today")
        case 1: String(localized: "refund.day.yesterday")
        default: String(format: String(localized: "refund.day.on"), day.shortLabel)
        }
    }
}

/// The sheet behind See how (TT-289, D155, Live view board 64): the trip's facts, the small print with GO's last day, and
/// the trip details the rider pastes into GO's form.
struct RefundSheet: Equatable {
    let line: Line?
    /// "Tue, Dec 15".
    let day: String
    /// "Union to Clarkson".
    let route: String
    /// "18 min late".
    let late: String
    let leftAt: String
    let dueAt: String
    let arrived: String
    let lead: String
    /// "GO decides each claim. … Claim by Jan 14."
    let smallPrint: String
    /// What Copy trip details puts on the pasteboard, one fact a line.
    let copyText: String

    /// Our page, which forwards to GO's claim page (`website/refund/`), so the link can follow GO if it moves.
    static let claimURL = URL(string: "https://traintimes.ca/refund")!

    init(_ ride: LateRide, formatter: any TimeFormatting) {
        line = ride.line
        day = ride.day.shortLabel
        route = String(
            format: String(localized: "refund.sheet.route"),
            StationNames.short(ride.originName), StationNames.short(ride.destinationName)
        )
        let minutes = TimeFormatter.duration(minutes: ride.minutesLate)
        late = String(format: String(localized: "refund.sheet.late"), minutes)
        leftAt = formatter.time(ride.departs)
        dueAt = formatter.time(ride.due)
        arrived = formatter.time(ride.arrived)
        lead = String(
            format: String(localized: "refund.sheet.lead"), TimeFormatter.duration(minutes: LateRideRule.minutesLate)
        )
        // "Jan 14" never breaks across two lines.
        smallPrint = String(
            format: String(localized: "refund.sheet.small_print"),
            formatter.shortDate(ride.claimBy.noon).replacingOccurrences(of: " ", with: "\u{00A0}")
        )
        copyText = [
            ride.lineName.map { String(format: String(localized: "refund.copy.train_line"), $0) }
                ?? String(localized: "refund.copy.train"),
            String(format: String(localized: "refund.copy.day"), ride.day.shortLabel, ride.day.year),
            String(
                format: String(localized: "refund.copy.route"),
                Self.formName(ride.originName), Self.formName(ride.destinationName)
            ),
            String(format: String(localized: "refund.copy.scheduled"), leftAt, dueAt),
            String(format: String(localized: "refund.copy.arrived"), arrived, minutes),
        ].joined(separator: "\n")
    }

    /// A station as GO's form lists it: "Union Station GO" is "Union Station", "Clarkson GO" is "Clarkson".
    static func formName(_ name: String) -> String {
        name.hasSuffix(" GO") && name.count > 3 ? String(name.dropLast(3)) : name
    }
}

/// The sheet (TT-289, D155, board 64): "Money back for a late train" with the close button, the lead, the trip card (line
/// tile, day, route, the Delay pill, then Left at, Due at and Arrived in Delay ink), "Claim on GO’s site", "Copy trip
/// details" (then "Copied" with a check for 2 s, a Tick) and the small print. A system sheet at the height of its content,
/// on the canvas ground.
struct RefundSheetView: View {
    let sheet: RefundSheet
    var onClaim: () -> Void = {}
    var onCopy: () -> Void = {}
    var onClose: () -> Void = {}
    /// "Copied" shows (snapshots set it).
    @State var copied = false

    @Environment(\.openURL) private var openURL
    @State private var height: CGFloat = 520
    @State private var copiedAt = 0

    private static let buttonHeight: CGFloat = 52

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: TTSpace.s3) {
                Text("refund.sheet.title")
                    .font(TTFont.introSheetTitle)
                    .tracking(-0.5)
                    .foregroundStyle(TTColor.ink)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                    .accessibilityAddTraits(.isHeader)
                    .frame(maxWidth: .infinity, alignment: .leading)
                GlassIconButton(systemName: "xmark", label: "button.close", tint: TTColor.ink, action: onClose)
                    .accessibilityIdentifier("refund.close")
            }
            .frame(minHeight: TTSize.targetMin)
            Text(verbatim: sheet.lead)
                .font(TTFont.subhead)
                .tracking(-0.2)
                .foregroundStyle(TTColor.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 6)
            card
                .padding(.top, TTSpace.s4)
            Button(feel: .press) {
                onClaim()
                openURL(RefundSheet.claimURL)
            } label: {
                HStack(spacing: TTSpace.s2) {
                    Text("refund.sheet.claim")
                    Image(systemName: "arrow.up.right")
                        .font(TTFont.headline)
                        .accessibilityHidden(true)
                }
                .frame(maxWidth: .infinity, minHeight: Self.buttonHeight)
            }
            .buttonStyle(.ttPrimary)
            .padding(.top, TTSpace.s4)
            .accessibilityIdentifier("refund.claim")
            copyButton
                .padding(.top, 10)
            Text(verbatim: sheet.smallPrint)
                .font(TTFont.footnote)
                .foregroundStyle(TTColor.inkSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity)
                .padding(.horizontal, TTSpace.s1)
                .padding(.top, 14)
        }
        .padding(.horizontal, TTSpace.s5)
        .padding(.top, 22)
        .padding(.bottom, TTSpace.s4)
        .frame(maxWidth: .infinity, alignment: .top)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationCornerRadius(TTRadius.sheet)
        .presentationBackground(TTColor.canvas)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("refund.sheet")
        // "Copied" goes back to "Copy trip details" 2 s after the last copy.
        .task(id: copiedAt) {
            guard copiedAt > 0 else { return }
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled else { return }
            withAnimation(TTMotion.cross) { copied = false }
        }
    }

    private var card: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: TTSpace.s3) {
                if let line = sheet.line { LineTile(line: line) }
                VStack(alignment: .leading, spacing: 0) {
                    Text(verbatim: sheet.day)
                        .font(TTFont.headline)
                        .foregroundStyle(TTColor.ink)
                    Text(verbatim: sheet.route)
                        .font(TTFont.subhead)
                        .foregroundStyle(TTColor.inkSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Text(verbatim: sheet.late)
                    .font(TTFont.badgeLarge)
                    .tracking(-0.2)
                    .monospacedDigit()
                    .foregroundStyle(TTColor.delayInk)
                    .lineLimit(1)
                    .padding(.horizontal, 10)
                    .frame(height: 28)
                    .background(TTColor.delayFill, in: Capsule())
                    .fixedSize()
            }
            Rectangle()
                .fill(TTColor.hairline)
                .frame(height: 1)
                .padding(.top, 14)
                .padding(.bottom, TTSpace.s3)
            HStack(alignment: .top, spacing: TTSpace.s2) {
                time("refund.sheet.left", sheet.leftAt)
                time("refund.sheet.due", sheet.dueAt)
                time("refund.sheet.arrived", sheet.arrived, ink: TTColor.delayInk)
            }
        }
        .padding(EdgeInsets(top: 14, leading: TTSpace.s4, bottom: TTSpace.s4, trailing: TTSpace.s4))
        .ttSheetCard(cornerRadius: TTRadius.question)
    }

    private func time(_ label: LocalizedStringKey, _ value: String, ink: Color = TTColor.ink) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .font(TTFont.footnote)
                .foregroundStyle(TTColor.inkSecondary)
            Text(verbatim: value)
                .font(TTFont.question)
                .tracking(-0.45)
                .monospacedDigit()
                .foregroundStyle(ink)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Copy trip details: an outline capsule in ink; once tapped, "Copied" with a check in the accent for 2 s.
    private var copyButton: some View {
        Button(feel: .choice) {
            UIPasteboard.general.string = sheet.copyText
            onCopy()
            withAnimation(TTMotion.cross) { copied = true }
            copiedAt += 1
        } label: {
            HStack(spacing: TTSpace.s2) {
                if copied {
                    Image(systemName: "checkmark")
                        .font(TTFont.headline)
                        .accessibilityHidden(true)
                }
                Text(copied ? "refund.sheet.copied" : "refund.sheet.copy")
            }
            .font(TTFont.headline)
            .tracking(-0.4)
            .foregroundStyle(copied ? TTColor.accent : TTColor.ink)
            .frame(maxWidth: .infinity, minHeight: Self.buttonHeight)
            .overlay(Capsule().strokeBorder(copied ? TTColor.accent : TTColor.controlBorder, lineWidth: 1))
            .contentShape(Capsule())
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityIdentifier("refund.copy")
    }
}

extension View {
    /// Presents the money back sheet over Schedule while See how has opened it (TT-289, D155).
    func refundSheet(_ lateRides: LateRides?, formatter: any TimeFormatting) -> some View {
        modifier(RefundSheetPresenter(lateRides: lateRides, formatter: formatter))
    }
}

private struct RefundSheetPresenter: ViewModifier {
    let lateRides: LateRides?
    let formatter: any TimeFormatting

    func body(content: Content) -> some View {
        content.sheet(isPresented: Binding(
            get: { lateRides?.showsSheet ?? false },
            set: { if !$0 { lateRides?.closeSheet() } }
        )) {
            if let lateRides, let ride = lateRides.entry?.ride {
                RefundSheetView(
                    sheet: RefundSheet(ride, formatter: formatter),
                    onClaim: { lateRides.claimed() },
                    onCopy: { lateRides.copied() },
                    onClose: { lateRides.closeSheet() }
                )
            }
        }
    }
}
