import SwiftUI

/// The bundled faces (Resources/Fonts, SIL OFL 1.1). IBM Plex Sans 3.006 is NoxForge's UI face;
/// DM Mono is the launch splash's status face only.
enum NoxiFont {
    /// IBM Plex Sans' own line height: hhea ascender 1025 + descender 275, no line gap, per 1000.
    /// Text spaced wider than this gets the difference as line spacing.
    static let naturalLeading: CGFloat = 1.30

    /// The three weights the scale uses: 400, 500 and 600 (DESIGN.md §3).
    enum Weight {
        case regular
        case medium
        case semibold

        /// The PostScript name `Font.custom` needs (read from each TTF's name table).
        var postScriptName: String {
            switch self {
            case .regular: return "IBMPlexSans"
            case .medium: return "IBMPlexSans-Medm"
            case .semibold: return "IBMPlexSans-SmBld"
            }
        }
    }

    /// DM Mono 400's PostScript name.
    static let monoPostScriptName = "DMMono-Regular"

    /// IBM Plex Sans at [size], scaling with Dynamic Type like [textStyle], digits tabular.
    static func plex(_ weight: Weight, size: CGFloat, relativeTo textStyle: Font.TextStyle = .body) -> Font {
        Font.custom(weight.postScriptName, size: size, relativeTo: textStyle).monospacedDigit()
    }

    /// DM Mono 400 at [size], a fixed size (the splash's status line).
    static func mono(size: CGFloat) -> Font {
        Font.custom(monoPostScriptName, fixedSize: size)
    }
}

/// One step of NoxForge's type scale (DESIGN.md §3, Android `theme/Type.kt`): size, weight and line
/// height. Line height 1.45 for reading text and 1.15 from 20 up, where tracking is −.02em; digits
/// tabular everywhere. Apply it with `.noxiText(_:)`.
struct NoxiTextStyle {
    let size: CGFloat
    let weight: NoxiFont.Weight
    /// Points between baselines, at the default Dynamic Type size.
    let lineHeight: CGFloat
    /// The Dynamic Type style the size scales with.
    let relativeTo: Font.TextStyle

    init(size: CGFloat, weight: NoxiFont.Weight, leading: CGFloat, relativeTo: Font.TextStyle) {
        self.init(size: size, weight: weight, lineHeight: size * leading, relativeTo: relativeTo)
    }

    init(size: CGFloat, weight: NoxiFont.Weight, lineHeight: CGFloat, relativeTo: Font.TextStyle) {
        self.size = size
        self.weight = weight
        self.lineHeight = lineHeight
        self.relativeTo = relativeTo
    }

    /// The face at this step's size and weight.
    var font: Font { NoxiFont.plex(weight, size: size, relativeTo: relativeTo) }

    /// −.02em from 20 up, 0 below.
    var tracking: CGFloat { size >= 20 ? -0.02 * size : 0 }

    /// The space SwiftUI adds between lines to reach `lineHeight`. As in Compose, the first line's
    /// top and the last line's bottom are not padded, and a line height under the face's own (the
    /// 1.15 headings) cannot pull lines closer, so it adds nothing.
    var lineSpacing: CGFloat { max(0, lineHeight - size * NoxiFont.naturalLeading) }

    /// The same step in another weight (Compose `fontWeight =` on a style).
    func weight(_ weight: NoxiFont.Weight) -> NoxiTextStyle {
        NoxiTextStyle(size: size, weight: weight, lineHeight: lineHeight, relativeTo: relativeTo)
    }

    /// The same step at another size, keeping its line height (Compose `style.copy(fontSize =)`).
    func size(_ size: CGFloat) -> NoxiTextStyle {
        NoxiTextStyle(size: size, weight: weight, lineHeight: lineHeight, relativeTo: relativeTo)
    }

    /// The same step with another line height in points (Compose `style.copy(lineHeight =)`).
    func lineHeight(_ lineHeight: CGFloat) -> NoxiTextStyle {
        NoxiTextStyle(size: size, weight: weight, lineHeight: lineHeight, relativeTo: relativeTo)
    }
}

extension NoxiTextStyle {
    private static let readingLeading: CGFloat = 1.45
    private static let headingLeading: CGFloat = 1.15

    /// 34 / 600, `displayLarge`: a number a screen exists for.
    static let hero = NoxiTextStyle(size: 34, weight: .semibold, leading: headingLeading, relativeTo: .largeTitle)

    /// 24 / 600, `titleLarge`: a page's title, an empty state's title.
    static let title = NoxiTextStyle(size: 24, weight: .semibold, leading: headingLeading, relativeTo: .title)

    /// 20 / 600, `titleMedium`: a sheet's title, a sub-page's title, the words heard while listening.
    static let heading = NoxiTextStyle(size: 20, weight: .semibold, leading: headingLeading, relativeTo: .title3)

    /// 16 / 400, `bodyLarge`: everything you read: answers, rows, fields.
    static let body = NoxiTextStyle(size: 16, weight: .regular, leading: readingLeading, relativeTo: .body)

    /// 16 / 600 at 1.3, `labelLarge` / `titleSmall`: buttons, a row that names a state.
    static let bodyStrong = NoxiTextStyle(size: 16, weight: .semibold, leading: 1.3, relativeTo: .body)

    /// 14 / 600 on the 16 / 600 line: a small pill button's label (`labelLarge.copy(fontSize = 14.sp)`).
    static let buttonSmall = bodyStrong.size(14)

    /// 14 / 400, `bodyMedium`: status text, a toast.
    static let supporting = NoxiTextStyle(size: 14, weight: .regular, leading: readingLeading, relativeTo: .subheadline)

    /// 13 / 400, `bodySmall`: footers, subtitles.
    static let caption = NoxiTextStyle(size: 13, weight: .regular, leading: readingLeading, relativeTo: .footnote)

    /// 13 / 500, `labelMedium`: section names, chips, captions.
    static let captionStrong = NoxiTextStyle(size: 13, weight: .medium, leading: readingLeading, relativeTo: .footnote)

    /// 13 / 400 on a 19.5 line: a section's footer (`SectionFooter`).
    static let footer = caption.lineHeight(19.5)

    /// 11 / 500, `labelSmall`: a tool badge. Nothing smaller.
    static let floor = NoxiTextStyle(size: 11, weight: .medium, leading: readingLeading, relativeTo: .caption2)
}

extension Font {
    /// 34 / 600.
    static let noxiHero = NoxiTextStyle.hero.font
    /// 24 / 600.
    static let noxiTitle = NoxiTextStyle.title.font
    /// 20 / 600.
    static let noxiHeading = NoxiTextStyle.heading.font
    /// 16 / 400.
    static let noxiBody = NoxiTextStyle.body.font
    /// 16 / 600.
    static let noxiBodyStrong = NoxiTextStyle.bodyStrong.font
    /// 14 / 600.
    static let noxiButtonSmall = NoxiTextStyle.buttonSmall.font
    /// 14 / 400.
    static let noxiSupporting = NoxiTextStyle.supporting.font
    /// 13 / 400.
    static let noxiCaption = NoxiTextStyle.caption.font
    /// 13 / 500.
    static let noxiCaptionStrong = NoxiTextStyle.captionStrong.font
    /// 11 / 500.
    static let noxiFloor = NoxiTextStyle.floor.font
}

/// Applies a step of the scale: the face, its line spacing and its tracking, both scaled with
/// Dynamic Type like the size.
struct NoxiTextModifier: ViewModifier {
    let style: NoxiTextStyle
    @ScaledMetric private var scale: CGFloat

    init(style: NoxiTextStyle) {
        self.style = style
        _scale = ScaledMetric(wrappedValue: 1, relativeTo: style.relativeTo)
    }

    func body(content: Content) -> some View {
        content
            .font(style.font)
            .lineSpacing(style.lineSpacing * scale)
            .tracking(style.tracking * scale)
    }
}

extension View {
    /// Sets IBM Plex Sans at [style]'s size, weight, line height and tracking, digits tabular.
    func noxiText(_ style: NoxiTextStyle) -> some View {
        modifier(NoxiTextModifier(style: style))
    }
}
