import NoxiCore
import SwiftUI
import UIKit

/// Mode icons (Android `icon/ModeIcons.kt`). A mode stores an SF Symbol name, the same on both apps;
/// Android maps each to a Material Symbol, iOS draws the symbol itself. A name this system does not
/// have (a mode made on a newer iOS, a typo in a settings file) draws a star, as Android does for a
/// name it does not know.
enum ModeIcons {
    /// What a mode with an unknown icon shows.
    static let fallback = "star.fill"

    /// The built-in modes' icons (iOS `VisionMode.swift`).
    static let builtIn: [String] = [
        "eye.fill",
        "wrench.and.screwdriver.fill",
        "thermometer.medium",
        "drop.fill",
        "bolt.fill",
        "qrcode.viewfinder",
        "shippingbox.fill",
        "exclamationmark.shield.fill",
        "doc.text.viewfinder",
    ]

    /// The icons a custom mode can pick, in the editor's grid order (iOS `SettingsView.iconOptions`).
    static let customChoices: [String] = [
        "star.fill", "heart.fill", "flame.fill", "leaf.fill",
        "hammer.fill", "paintbrush.fill", "wrench.fill", "scissors",
        "cart.fill", "bag.fill", "creditcard.fill", "house.fill",
        "building.2.fill", "car.fill", "airplane", "bus.fill",
        "cross.case.fill", "stethoscope", "pill.fill", "syringe.fill",
        "book.fill", "graduationcap.fill", "pencil", "ruler.fill",
        "music.note", "film.fill", "camera.fill", "photo.fill",
        "gamecontroller.fill", "sportscourt.fill", "figure.walk", "dumbbell.fill",
        "cup.and.saucer.fill", "fork.knife", "wineglass.fill", "birthday.cake.fill",
        "pawprint.fill", "globe", "map.fill", "location.fill",
        "magnifyingglass", "lightbulb.fill", "antenna.radiowaves.left.and.right", "wifi",
        "lock.fill", "key.fill", "shield.fill", "checkmark.seal.fill",
        "chart.bar.fill", "chart.pie.fill", "function", "number",
    ]

    /// Every name the Android app draws with its own glyph.
    static var knownNames: Set<String> { Set(builtIn + customChoices) }

    /// [sfName] when this system has it, else the star.
    static func symbolName(_ sfName: String) -> String {
        UIImage(systemName: sfName) != nil ? sfName : fallback
    }

    /// The mode glyph as an image; tint it with `foregroundStyle`.
    static func image(_ sfName: String) -> Image {
        Image(systemName: symbolName(sfName))
    }
}

/// `#RRGGBB` as stored by iOS; the system orange's value when it cannot be read (Android
/// `modeColor`, iOS `hexToColor`).
func modeColor(hex: String) -> Color {
    let digits = hex.hasPrefix("#") ? String(hex.dropFirst()) : hex
    guard digits.count == 6, let rgb = UInt32(digits, radix: 16) else { return modeColorFallback }
    return Color(noxiHex: rgb)
}

/// iOS `hexToColor`'s fallback as Android resolves it: #E87B35.
let modeColorFallback = Color(noxiHex: 0xE87B35)

/// A mode's glyph in a [size]-point box (20/24 of it, as `NoxiIconView`), in [color].
struct ModeIconView: View {
    let sfName: String
    var size: CGFloat = 24
    var color: Color = Graphite.label2

    var body: some View {
        ModeIcons.image(sfName)
            .resizable()
            .scaledToFit()
            .frame(width: size * symbolScale, height: size * symbolScale)
            .frame(width: size, height: size)
            .foregroundStyle(color)
            .accessibilityHidden(true)
    }
}

// Qualified: while the old app-module `VisionMode` (Models/VisionMode.swift) exists, a bare
// `VisionMode` here would name that one, not the NoxiCore type the session and settings use.
extension NoxiCore.VisionMode {
    /// The mode's glyph (Android `VisionMode.iconRes`).
    var iconImage: Image { ModeIcons.image(icon) }

    /// The mode's own colour (Android `VisionMode.uiColor`). It shows in one place: the glyph on
    /// the mode's tile in Settings and in the mode editor (DESIGN.md §2.5).
    var uiColor: Color { modeColor(hex: color) }
}
