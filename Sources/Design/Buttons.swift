import SwiftUI

/// Filled pill, the one main action on a screen. Disabled shows a grey pill.
struct PrimaryButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(TTFont.headline)
            .foregroundStyle(isEnabled ? TTColor.onAccent : TTColor.inkSecondary)
            .padding(.horizontal, TTSpace.s5)
            .frame(minHeight: TTSize.targetMin + TTSpace.s1)
            .background(isEnabled ? (configuration.isPressed ? TTColor.accentPressed : TTColor.accent) : TTColor.surfaceRaised, in: Capsule())
            .pressScale(configuration.isPressed)
    }
}

/// "Show trains" on the route form (TT-161, D54): a tinted Liquid Glass capsule on iOS 26 and later, the filled pill before
/// it. Disabled is the same grey pill as `.ttPrimary`.
struct GlassPrimaryButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        StyledLabel(configuration: configuration)
    }

    private struct StyledLabel: View {
        @Environment(\.isEnabled) private var isEnabled
        /// Off in snapshot tests that draw the button (TT-168): dark glass is drawn differently from one run to the next.
        @Environment(\.rendersGlass) private var rendersGlass
        let configuration: ButtonStyleConfiguration

        var body: some View {
            if #available(iOS 26, *), isEnabled, rendersGlass {
                configuration.label
                    .font(TTFont.headline)
                    .foregroundStyle(TTColor.onAccent)
                    .padding(.horizontal, TTSpace.s5)
                    .frame(minHeight: TTSize.targetMin + TTSpace.s1)
                    .glassEffect(.regular.tint(TTColor.accent).interactive(), in: Capsule())
                    .contentShape(Capsule())
            } else {
                configuration.label
                    .font(TTFont.headline)
                    .foregroundStyle(isEnabled ? TTColor.onAccent : TTColor.inkSecondary)
                    .padding(.horizontal, TTSpace.s5)
                    .frame(minHeight: TTSize.targetMin + TTSpace.s1)
                    .background(
                        isEnabled ? (configuration.isPressed ? TTColor.accentPressed : TTColor.accent) : TTColor.surfaceRaised,
                        in: Capsule()
                    )
                    .pressScale(configuration.isPressed)
            }
        }
    }
}

/// Outlined pill.
struct SecondaryButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(TTFont.headline)
            .foregroundStyle(TTColor.accent)
            .padding(.horizontal, TTSpace.s5)
            .frame(minHeight: TTSize.targetMin + TTSpace.s1)
            .overlay(Capsule().strokeBorder(TTColor.controlBorder, lineWidth: 1))
            .contentShape(Capsule())
            .pressScale(configuration.isPressed)
    }
}

/// Accent text with a 44 pt target.
struct TextButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(TTFont.body)
            .foregroundStyle(TTColor.accent)
            .padding(.horizontal, TTSpace.s2)
            .frame(minHeight: TTSize.targetMin)
            .contentShape(Rectangle())
            .pressScale(configuration.isPressed)
    }
}

extension ButtonStyle where Self == PrimaryButtonStyle { static var ttPrimary: Self { .init() } }
extension ButtonStyle where Self == GlassPrimaryButtonStyle { static var ttGlassPrimary: Self { .init() } }
extension ButtonStyle where Self == SecondaryButtonStyle { static var ttSecondary: Self { .init() } }
extension ButtonStyle where Self == TextButtonStyle { static var ttText: Self { .init() } }

/// 44 pt target, `TTSize.iconButtonGlyph` glyph in ink-secondary, as the canvas's `.icon-btn`. Filled glyphs (bell.fill,
/// star.fill) and `isSelected` use the accent; disabled is ink-tertiary.
struct IconButton: View {
    @Environment(\.isEnabled) private var isEnabled
    let systemName: String
    let label: Text
    var isSelected = false
    /// The tap's feel (TT-279, D147); nil only when the action plays its own.
    var feel: HapticMoment? = .press
    let action: () -> Void

    init(
        systemName: String, label: LocalizedStringKey, isSelected: Bool = false, feel: HapticMoment? = .press,
        action: @escaping () -> Void
    ) {
        self.init(systemName: systemName, label: Text(label), isSelected: isSelected, feel: feel, action: action)
    }

    /// A label formatted from `Localizable.strings`, such as "Alert for 7:32 AM train".
    init(
        systemName: String, label: Text, isSelected: Bool = false, feel: HapticMoment? = .press,
        action: @escaping () -> Void
    ) {
        self.systemName = systemName
        self.label = label
        self.isSelected = isSelected
        self.feel = feel
        self.action = action
    }

    /// The glyph and the tap target in points; the defaults are the canvas's `.icon-btn` (the timeline bell is 26 in 48, D49).
    private var glyph = TTSize.iconButtonGlyph
    private var target = TTSize.targetMin

    func sized(glyph: CGFloat, target: CGFloat) -> IconButton {
        var copy = self
        copy.glyph = glyph
        copy.target = target
        return copy
    }

    var body: some View {
        Button(feel: feel, action: action) {
            Image(systemName: systemName)
                .font(.system(size: glyph))
                .foregroundStyle(!isEnabled ? TTColor.inkTertiary : systemName.hasSuffix(".fill") || isSelected ? TTColor.accent : TTColor.inkSecondary)
                .frame(width: target, height: target)
                .background(isSelected ? TTColor.surfaceRaised : .clear, in: Circle())
                .contentShape(Circle())
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityLabel(label)
    }
}

/// A round control floating over content, 44 pt (D49): Liquid Glass on iOS 26 and later, a raised surface before it.
/// Accent glyph unless `tint` says otherwise (ink for the picker's X and the Trip details close button); dimmed when disabled.
struct GlassIconButton: View {
    @Environment(\.isEnabled) private var isEnabled
    let systemName: String
    let label: LocalizedStringKey
    var tint: Color = TTColor.accent
    /// The tap's feel (TT-279, D147): Close and Back tap too; nil only when the action plays its own.
    var feel: HapticMoment? = .press
    let action: () -> Void

    var body: some View {
        Button(feel: feel, action: action) {
            glyph
                .frame(width: TTSize.targetMin, height: TTSize.targetMin)
                .ttGlass(in: Circle())
                .contentShape(Circle())
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityLabel(Text(label))
    }

    private var glyph: some View {
        Image(systemName: systemName)
            .font(.system(size: TTSize.iconButtonGlyph, weight: .semibold))
            .foregroundStyle(isEnabled ? tint : TTColor.inkTertiary)
            .opacity(isEnabled ? 1 : 0.55)
    }
}

extension EnvironmentValues {
    /// Off in the Trip details snapshot tests: dark Liquid Glass is drawn differently from one run to the next (the glass
    /// adapts to what is behind it, 5% of the image in one run), so the snapshots draw the fallback surface instead.
    @Entry var rendersGlass: Bool = true
}

/// `ttGlass`: the glass, or its solid fallback before iOS 26 and when `rendersGlass` is off.
private struct GlassBackground<S: Shape>: ViewModifier {
    @Environment(\.rendersGlass) private var rendersGlass
    let tint: Color?
    let shape: S
    /// Off for a control whose content follows the clock (the route card's swap button and X, D59, TT-196): interactive
    /// glass swells on touch and eases its content and size on its own spring.
    var interactive = true

    func body(content: Content) -> some View {
        if #available(iOS 26, *), rendersGlass {
            content.glassEffect(glass, in: shape)
        } else {
            content.background(tint ?? TTColor.surfaceRaised, in: shape)
        }
    }

    @available(iOS 26, *)
    private var glass: Glass {
        let glass = tint.map { Glass.regular.tint($0) } ?? Glass.regular
        return interactive ? glass.interactive() : glass
    }
}

extension View {
    /// Liquid Glass in `shape` on iOS 26 and later; a raised surface on earlier systems (D49). Only for controls that
    /// float over content: cards and tiles stay solid.
    /// `interactive: false` keeps the glass still under a touch (the swap button, D59).
    func ttGlass(in shape: some Shape, interactive: Bool = true) -> some View {
        modifier(GlassBackground(tint: nil, shape: shape, interactive: interactive))
    }

    /// The same glass tinted with `tint` (TT-163: the floating alert button); the solid tint colour before iOS 26.
    /// `interactive: false` for a button drawn again each second (the ride's Done, TT-221).
    func ttGlass(tint: Color, in shape: some Shape, interactive: Bool = true) -> some View {
        modifier(GlassBackground(tint: tint, shape: shape, interactive: interactive))
    }
}

extension View {
    /// The surface of the station picker's suggestions (TT-161, D54): the route card's own surface continued below it, flat
    /// at the top where it meets the card and rounded at the bottom. One soft shadow wraps the card and the panel together
    /// (`StackShadow`). The content is clipped to the same shape first, so rows keep the rounded corners.
    func ttAttachedPanel(cornerRadius: CGFloat) -> some View {
        modifier(AttachedPanelSurface(cornerRadius: cornerRadius))
    }
}

private struct AttachedPanelSurface: ViewModifier {
    let cornerRadius: CGFloat

    func body(content: Content) -> some View {
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: 0, bottomLeadingRadius: cornerRadius, bottomTrailingRadius: cornerRadius, topTrailingRadius: 0
        )
        content
            .clipShape(shape)
            .background(TTColor.surface, in: shape)
            .background { StackShadow(cornerRadius: cornerRadius) }
    }
}

/// The shadow of the whole stack, the route card above and the panel below it: canvas `0 16 22`, the ink at 14 % in light
/// and black at 55 % in dark. The card is drawn under the panel's layer, so the shadow is cast by the stack's outline and
/// then cut away inside it (an even-odd mask), leaving only what falls outside the card and the panel.
private struct StackShadow: View {
    @Environment(\.colorScheme) private var colorScheme
    let cornerRadius: CGFloat

    /// How far the card reaches above the panel's top edge: two 48 pt rows, less the 1 pt the panel overlaps the card by.
    private static let cardReach = 2 * RouteCard.rowHeight - 1
    /// The mask is this much larger than the panel on every side, which is room for the blur and the 16 pt drop.
    private static let margin: CGFloat = 96

    var body: some View {
        let colour = colorScheme == .dark ? Color.black.opacity(0.55) : TTColor.ink.opacity(0.14)
        // Half a point inside the cut-out, so the antialiased edge of the fill never shows outside the stack.
        RoundedRectangle(cornerRadius: cornerRadius)
            .fill(.black)
            .padding(EdgeInsets(top: -Self.cardReach + 0.5, leading: 0.5, bottom: 0.5, trailing: 0.5))
            .shadow(color: colour, radius: 22, x: 0, y: 16)
            .mask {
                Outside(cornerRadius: cornerRadius, reach: Self.cardReach, margin: Self.margin)
                    .fill(.black, style: FillStyle(eoFill: true))
                    .padding(-Self.margin)
            }
            .allowsHitTesting(false)
    }

    /// Everything inside the rectangle `margin` past the panel on every side, except the stack's outline (the panel plus the
    /// card above it, `reach` tall, with one point more of room along the top).
    private struct Outside: Shape {
        let cornerRadius: CGFloat
        let reach: CGFloat
        let margin: CGFloat

        func path(in rect: CGRect) -> Path {
            var path = Path()
            path.addRect(rect)
            let stack = CGRect(
                x: rect.minX + margin, y: rect.minY + margin - reach - 1,
                width: rect.width - 2 * margin, height: rect.height - 2 * margin + reach + 1
            )
            path.addPath(Path(roundedRect: stack, cornerRadius: cornerRadius, style: .continuous))
            return path
        }
    }
}

struct PressScaleStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.pressScale(configuration.isPressed)
    }
}

/// A train card's press (TT-214, D95): reports `isPressed` so the card and the bell over it sink together (`cardPress`).
/// A button style, so a scroll that starts on a card does not press it.
struct CardPressStyle: ButtonStyle {
    @Binding var isPressed: Bool

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .onChange(of: configuration.isPressed) { _, pressed in isPressed = pressed }
    }
}

extension View {
    /// A held card sinks to 0.98 in 0.1 s ease-out and comes back on `TTMotion.cardPressBack`; Reduce Motion keeps it still.
    func cardPress(_ isPressed: Bool, reduceMotion: Bool) -> some View {
        scaleEffect(isPressed && !reduceMotion ? 0.98 : 1)
            .animation(isPressed ? TTMotion.cardPressDown : TTMotion.cardPressBack, value: isPressed)
    }

    /// Buttons scale to 0.97 on press, 0.2 s ease-out.
    func pressScale(_ isPressed: Bool) -> some View {
        scaleEffect(isPressed ? 0.97 : 1).animation(.easeOut(duration: 0.2), value: isPressed)
    }
}

#Preview("Buttons") { ButtonsGallery() }
#Preview("Buttons dark") { ButtonsGallery().preferredColorScheme(.dark) }
