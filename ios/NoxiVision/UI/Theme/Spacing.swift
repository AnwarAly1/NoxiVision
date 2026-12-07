import CoreGraphics

/// NoxForge spacing (DESIGN.md §4, Android `component/Layout.kt`): 4 · 8 · 12 · 16 · 24 · 32 · 48,
/// on a 4 pt grid.
enum Spacing {
    /// 4: inside a chip; an icon and its label.
    static let s4: CGFloat = 4

    /// 8: a section's name and its card; rows of buttons.
    static let s8: CGFloat = 8

    /// 12: inside a row; a card's inner padding over the camera.
    static let s12: CGFloat = 12

    /// 16: the side gutter; between cards.
    static let s16: CGFloat = 16

    /// 24: between sections.
    static let s24: CGFloat = 24

    /// 32: the deck's side inset.
    static let s32: CGFloat = 32

    /// 48: the foot of a scrolling page.
    static let s48: CGFloat = 48

    /// The side gutter and the gap between cards (Android `Spacing.Gutter`).
    static let gutter: CGFloat = s16

    /// Between sections (Android `Spacing.Section`).
    static let section: CGFloat = s24

    /// The deck's side inset.
    static let deckInset: CGFloat = s32

    /// The foot of a scrolling page.
    static let pageFoot: CGFloat = s48

    /// Where a row's text starts after a glyph: the 16 inset, a 22 glyph rail and a 12 gap.
    static let rowInsetGlyph: CGFloat = 50

    /// Where a row's text starts after a 32 `IconTile`.
    static let rowInsetTile: CGFloat = 60

    /// The smallest touch target (DESIGN.md §9): 48, or 44 for an inline pill.
    static let minTarget: CGFloat = 48
}
