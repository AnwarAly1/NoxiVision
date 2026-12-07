import SwiftUI
import UIKit

/// NoxForge's default theme, "Graphite", dark only (android/design/DESIGN.md §2; Android
/// `core/ui/.../theme/Color.kt`). A ground, three surface steps above it, one ink at four strengths
/// and one accent. Elevation is a step up this ramp, never a shadow. Colour is functional, never
/// decorative: no gradients, no second accent.
enum Graphite {
    // MARK: Ground and surfaces

    /// `--bg`: the page.
    static let ground = Color(uiColor: GraphiteUIColor.ground)

    /// `--bg-el`: a sheet, a dialog.
    static let elevated = Color(uiColor: GraphiteUIColor.elevated)

    /// `--surface`: a card, a grouped list.
    static let surface = Color(uiColor: GraphiteUIColor.surface)

    /// `--surface-2`: a control on a card: a field, a tile, a tinted button.
    static let surface2 = Color(uiColor: GraphiteUIColor.surface2)

    /// `--surface-3`: a control pressed; your own bubble.
    static let surface3 = Color(uiColor: GraphiteUIColor.surface3)

    // MARK: The ink ladder

    /// `--label`: the thing you came for: a title, an answer, a value you typed.
    static let ink = Color(uiColor: GraphiteUIColor.ink)

    /// `--label-2` (ink / .70): supporting text, values in a row, a button's quiet label.
    static let label2 = Color(uiColor: GraphiteUIColor.label2)

    /// `--label-3` (ink / .56): captions, section names, footers, placeholders.
    static let label3 = Color(uiColor: GraphiteUIColor.label3)

    /// `--label-4` (ink / .22): chevrons, the sheet's grabber, dots. Never text.
    static let label4 = Color(uiColor: GraphiteUIColor.label4)

    /// `--line` (ink / .10): the hairline around something floating.
    static let line = Color(uiColor: GraphiteUIColor.line)

    /// `--sep` (ink / .09): the hairline between rows, flush with their text.
    static let separator = Color(uiColor: GraphiteUIColor.separator)

    // MARK: The accent

    /// `--acc`: pale steel. The primary action and where you are, and nothing else.
    static let accent = Color(uiColor: GraphiteUIColor.accent)

    /// `--acc-2`: the accent while pressed.
    static let accentPressed = Color(uiColor: GraphiteUIColor.accentPressed)

    /// `--acc-text`: the accent as text (a link).
    static let accentText = Color(uiColor: GraphiteUIColor.accentText)

    /// `--on-acc`: text and icons on the accent.
    static let onAccent = Color(uiColor: GraphiteUIColor.onAccent)

    /// `--acc-soft` (accent / .16): the selected thumb of a segmented control or the mode wheel.
    static let accentSoft = Color(uiColor: GraphiteUIColor.accentSoft)

    /// `--acc-line` (accent / .34): the hairline around `accentSoft`.
    static let accentLine = Color(uiColor: GraphiteUIColor.accentLine)

    // MARK: Status

    /// `--success`: status only, always with a word or a glyph.
    static let success = Color(uiColor: GraphiteUIColor.success)

    /// `--warning`: status only, always with a word or a glyph.
    static let warning = Color(uiColor: GraphiteUIColor.warning)

    /// `--danger`: errors, a live microphone, destructive actions.
    static let danger = Color(uiColor: GraphiteUIColor.danger)

    /// What floats over the camera: the ground at .88, like NoxForge's tab bar.
    static let bar = Color(uiColor: GraphiteUIColor.bar)
}

/// The same tokens as `UIColor`, for UIKit (window backgrounds, appearance proxies).
enum GraphiteUIColor {
    static let ground = UIColor(noxiHex: 0x1F2123)
    static let elevated = UIColor(noxiHex: 0x27282B)
    static let surface = UIColor(noxiHex: 0x2D2E32)
    static let surface2 = UIColor(noxiHex: 0x37393F)
    static let surface3 = UIColor(noxiHex: 0x42454D)

    static let ink = UIColor(noxiHex: 0xE9E9EB)
    static let label2 = UIColor(noxiHex: 0xE9E9EB, alpha: 0.70)
    static let label3 = UIColor(noxiHex: 0xE9E9EB, alpha: 0.56)
    static let label4 = UIColor(noxiHex: 0xE9E9EB, alpha: 0.22)
    static let line = UIColor(noxiHex: 0xE9E9EB, alpha: 0.10)
    static let separator = UIColor(noxiHex: 0xE9E9EB, alpha: 0.09)

    static let accent = UIColor(noxiHex: 0xD2DAE5)
    static let accentPressed = UIColor(noxiHex: 0xBCC8D7)
    static let accentText = UIColor(noxiHex: 0xC2CFE0)
    static let onAccent = UIColor(noxiHex: 0x0E0F11)
    static let accentSoft = UIColor(noxiHex: 0xD2DAE5, alpha: 0.16)
    static let accentLine = UIColor(noxiHex: 0xD2DAE5, alpha: 0.34)

    static let success = UIColor(noxiHex: 0x54B780)
    static let warning = UIColor(noxiHex: 0xD9A441)
    static let danger = UIColor(noxiHex: 0xF2787C)

    static let bar = UIColor(noxiHex: 0x1F2123, alpha: 0.88)
}

extension UIColor {
    /// An sRGB colour from `0xRRGGBB`.
    convenience init(noxiHex rgb: UInt32, alpha: CGFloat = 1) {
        self.init(
            red: CGFloat((rgb >> 16) & 0xFF) / 255,
            green: CGFloat((rgb >> 8) & 0xFF) / 255,
            blue: CGFloat(rgb & 0xFF) / 255,
            alpha: alpha
        )
    }
}

extension Color {
    /// An sRGB colour from `0xRRGGBB`.
    init(noxiHex rgb: UInt32, opacity: Double = 1) {
        self.init(
            .sRGB,
            red: Double((rgb >> 16) & 0xFF) / 255,
            green: Double((rgb >> 8) & 0xFF) / 255,
            blue: Double(rgb & 0xFF) / 255,
            opacity: opacity
        )
    }
}
