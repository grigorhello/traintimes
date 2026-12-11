import SwiftUI

/// A one-time strip under the day strip, in the ride strip's slot until it is answered: a glyph in the accent and a title,
/// the line that says what it does and that Settings turns it off, then OK, which fills the width, and Turn off, as wide as
/// its words. The automatic ride's (TT-243, D120): the train glyph and "Rides start by themselves"
/// (`autoRide(onOK:onTurnOff:)`); Automatic direction's (TT-236) gave way to the first turn's sheet (TT-265, D135). The
/// train question's metrics (22 pt corners, 20 pt bold title, 44 pt buttons, 14/16 padding), not its card: that one has no
/// body line, fixed ids and a fixed 88 pt No.
struct DirectionStripCard: View {
    let title: LocalizedStringKey
    let line: LocalizedStringKey
    /// The card's identifier; its buttons are `<id>.ok` and `<id>.off`.
    let id: String
    var onOK: () -> Void = {}
    var onTurnOff: () -> Void = {}

    /// The automatic ride's strip (TT-243): once, after the first ride that started by itself.
    static func autoRide(onOK: @escaping () -> Void = {}, onTurnOff: @escaping () -> Void = {}) -> DirectionStripCard {
        DirectionStripCard(
            title: "autoride.strip.title", line: "autoride.strip.body", id: "autoride.strip", onOK: onOK, onTurnOff: onTurnOff
        )
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                TrainGlyph()
                    .fill(TTColor.accent, style: FillStyle(eoFill: true))
                    .frame(width: 22, height: 22)
                    .frame(width: 20, height: 20)
                    .accessibilityHidden(true)
                Text(title)
                    .font(TTFont.question)
                    .tracking(-0.5)
                    .foregroundStyle(TTColor.ink)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                    .accessibilityAddTraits(.isHeader)
            }
            Text(line)
                .font(TTFont.subhead)
                .tracking(-0.2)
                .foregroundStyle(TTColor.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 6)
            HStack(spacing: 10) {
                // Both answers tap in `AutoRideStrip` (`ok()`, `turnOff()`).
                Button(feel: nil, action: onOK) {
                    Text("direction.strip.ok").frame(maxWidth: .infinity)
                }
                .buttonStyle(QuestionButtonStyle(isPrimary: true))
                .accessibilityIdentifier(id + ".ok")
                Button(feel: nil, action: onTurnOff) {
                    // The canvas's 20 pt each side, less the style's 16.
                    Text("direction.strip.off").padding(.horizontal, TTSpace.s5 - TTSpace.s4)
                }
                .buttonStyle(QuestionButtonStyle(isPrimary: false))
                .fixedSize()
                .accessibilityIdentifier(id + ".off")
            }
            .padding(.top, TTSpace.s3)
        }
        .padding(EdgeInsets(top: 14, leading: TTSpace.s4, bottom: 14, trailing: TTSpace.s4))
        .frame(maxWidth: .infinity, alignment: .leading)
        .ttSheetCard(cornerRadius: TTRadius.question)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(id)
    }
}
