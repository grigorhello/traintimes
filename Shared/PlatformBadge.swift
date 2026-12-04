import SwiftUI

/// The platform pill (TT-199, D82): the posted number in bold on a tinted pill, or a dash on a grey one while it is not
/// posted yet. One shape for every place that shows a platform; the app (`PlatformTag`, with its tokens) and the Live
/// Activity (its own dark palette) give it colours and a size, and put the "Platform" label before it.
struct PlatformBadge: View {
    struct Palette: Sendable {
        let numberInk: Color
        let numberFill: Color
        let dashInk: Color
        let dashFill: Color
        /// A ring around the dash's pill (the Live Activity's departure card, TT-272, D140: an outline with no fill).
        var dashEdge: Color? = nil
    }

    /// The pill's measures when they do not follow the number's size: the Live Activity's departure card grows the pill
    /// to its 44 pt row (TT-272, D140).
    struct Metrics: Sendable {
        let height: CGFloat
        let minWidth: CGFloat
        let padding: CGFloat
        let radius: CGFloat
        let tracking: CGFloat
        let dash: CGSize
    }

    /// "7"; nil draws the dash.
    let number: String?
    /// The number's point size; without `metrics` the pill (1.6 times as tall), the dash and the corners scale from it.
    var size: CGFloat = 17
    let palette: Palette
    var metrics: Metrics? = nil

    var body: some View {
        let measures = self.metrics ?? Metrics(
            height: size * 1.6, minWidth: size * 2.45, padding: size * 0.55, radius: size * 0.38, tracking: 0,
            dash: CGSize(width: size, height: max(2, size * 0.15))
        )
        let shape = RoundedRectangle(cornerRadius: measures.radius, style: .continuous)
        ZStack {
            if let number {
                // Tracking only where it is set, so every other pill draws as it always has.
                let plain = Text(verbatim: number).font(.system(size: size, weight: .bold))
                let tracked = measures.tracking == 0 ? plain : plain.tracking(measures.tracking)
                tracked
                    .monospacedDigit()
                    .foregroundStyle(palette.numberInk)
                    .lineLimit(1)
                    .fixedSize()
                    .padding(.horizontal, measures.padding)
            } else {
                Capsule()
                    .fill(palette.dashInk)
                    .frame(width: measures.dash.width, height: measures.dash.height)
            }
        }
        .frame(minWidth: measures.minWidth)
        .frame(height: measures.height)
        .background(number == nil ? palette.dashFill : palette.numberFill, in: shape)
        .overlay {
            if number == nil, let edge = palette.dashEdge {
                shape.strokeBorder(edge, lineWidth: 1.5)
            }
        }
    }
}
