import SwiftUI

/// A one-time strip under the day strip, in the ride strip's slot until it is answered: a glyph in the accent and a title,
/// the line that says what it does and that Settings turns it off, then OK, which fills the width, and Turn off, as wide as
/// its words. The automatic ride's (TT-243, D120): the train glyph and "Rides start by themselves"
/// (`autoRide(onOK:onTurnOff:)`); Automatic direction's (TT-236) gave way to the first turn's sheet (TT-265, D135). The
/// money back reminder's (TT-289, D155) has the "$" coin, "See how" and "Not now" (`refund(_:onSeeHow:onNotNow:)`); the
/// first train strip's (TT-288, D159) the filled bell, "Show me" and "Not now" (`firstTrain(onShowMe:onNotNow:)`). The
/// train question's metrics (22 pt corners, 20 pt bold title, 44 pt buttons, 14/16 padding), not its card: that one has no
/// body line, fixed ids and a fixed 88 pt No.
struct DirectionStripCard: View {
    enum Glyph {
        case train
        /// The money back reminder's "$" in an accent coin (TT-289).
        case coin
        /// The first train strip's filled bell in the accent (TT-288).
        case bell
    }

    let title: Text
    let line: Text
    /// The card's identifier; its buttons are `<id>.ok` and `<id>.off`.
    let id: String
    var glyph: Glyph = .train
    var okLabel: LocalizedStringKey = "direction.strip.ok"
    var offLabel: LocalizedStringKey = "direction.strip.off"
    /// Each button's feel: nil where the answer plays its own (the automatic ride's, in `AutoRideStrip`).
    var feel: HapticMoment?
    var onOK: () -> Void = {}
    var onTurnOff: () -> Void = {}

    /// The automatic ride's strip (TT-243): once, after the first ride that started by itself.
    static func autoRide(onOK: @escaping () -> Void = {}, onTurnOff: @escaping () -> Void = {}) -> DirectionStripCard {
        DirectionStripCard(
            title: Text("autoride.strip.title"), line: Text("autoride.strip.body"), id: "autoride.strip",
            onOK: onOK, onTurnOff: onTurnOff
        )
    }

    /// The money back strip (TT-289, D155): "Arrived 18 min late", "GO may refund your 5:13 PM trip yesterday.", See how
    /// and Not now, each a Tap.
    static func refund(
        _ strip: RefundStrip, onSeeHow: @escaping () -> Void = {}, onNotNow: @escaping () -> Void = {}
    ) -> DirectionStripCard {
        DirectionStripCard(
            title: Text(verbatim: strip.title), line: Text(verbatim: strip.line), id: "refund.strip", glyph: .coin,
            okLabel: "refund.strip.see_how", offLabel: "refund.strip.not_now", feel: .press,
            onOK: onSeeHow, onTurnOff: onNotNow
        )
    }

    /// The first train strip (TT-288, D159, Schedule canvas board 29): "Got a usual train?", "Tap its bell to see it on your
    /// Lock Screen.", Show me and Not now, each a Tap.
    static func firstTrain(onShowMe: @escaping () -> Void = {}, onNotNow: @escaping () -> Void = {}) -> DirectionStripCard {
        DirectionStripCard(
            title: Text("firsttrain.strip.title"), line: Text("firsttrain.strip.line"), id: "firstTrain.strip", glyph: .bell,
            okLabel: "firsttrain.strip.show_me", offLabel: "firsttrain.strip.not_now", feel: .press,
            onOK: onShowMe, onTurnOff: onNotNow
        )
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                glyphView
                    .frame(width: 20, height: 20)
                    .accessibilityHidden(true)
                title
                    .font(TTFont.question)
                    .tracking(-0.5)
                    .foregroundStyle(TTColor.ink)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                    .accessibilityAddTraits(.isHeader)
            }
            line
                .font(TTFont.subhead)
                .tracking(-0.2)
                .foregroundStyle(TTColor.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 6)
            HStack(spacing: 10) {
                // The automatic ride's answers tap in `AutoRideStrip` (`ok()`, `turnOff()`); the refund strip's here.
                Button(feel: feel, action: onOK) {
                    Text(okLabel).frame(maxWidth: .infinity)
                }
                .buttonStyle(QuestionButtonStyle(isPrimary: true))
                .accessibilityIdentifier(id + ".ok")
                Button(feel: feel, action: onTurnOff) {
                    // The canvas's 20 pt each side, less the style's 16.
                    Text(offLabel).padding(.horizontal, TTSpace.s5 - TTSpace.s4)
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

    @ViewBuilder private var glyphView: some View {
        switch glyph {
        case .train:
            TrainGlyph()
                .fill(TTColor.accent, style: FillStyle(eoFill: true))
                .frame(width: 22, height: 22)
        case .coin:
            Circle()
                .fill(TTColor.accent)
                .frame(width: 22, height: 22)
                .overlay {
                    Text(verbatim: "$")
                        .font(TTFont.refundCoin)
                        .foregroundStyle(TTColor.onAccent)
                }
        case .bell:
            Image(systemName: "bell.fill")
                .resizable()
                .scaledToFit()
                .foregroundStyle(TTColor.accent)
                .frame(width: 20, height: 20)
                .frame(width: 22, height: 22)
        }
    }
}
