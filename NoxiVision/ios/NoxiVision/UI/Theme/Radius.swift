import CoreGraphics

/// NoxForge's radius scale (DESIGN.md §5, Android `theme/Shape.kt`): a corner says what a thing is.
/// Pills (buttons, the status capsule, the shutter) are fully round: `Capsule()` / `Circle()`.
enum Radius {
    /// 6: a chip, a tag, a badge.
    static let xs: CGFloat = 6

    /// 10: a list row, a settings tile.
    static let sm: CGFloat = 10

    /// 14: an icon tile, a mode's big tile.
    static let tile: CGFloat = 14

    /// 16: a field, a bubble, a block that is not a card.
    static let md: CGFloat = 16

    /// 22: a card, a grouped list, a sheet's top, a toast.
    static let card: CGFloat = 22
}
