import SwiftUI
import UIKit

/// The app's glyphs (Android `icon/NoxiIcons.kt`). Android draws Material Symbols Outlined; here
/// each is the SF Symbol that says the same thing, with a fallback for a name the system lacks.
/// Three have no SF Symbol (Bluetooth, link off, no photography): they are the Android app's own
/// Material Symbols, as template SVGs in the asset catalog (`NoxiIcon…` image sets).
/// The logo is not a glyph: draw it with `NoxiLogo`.
enum NoxiIcon: Hashable, CaseIterable {
    case addCircle
    case alarm
    case arrowBack
    case arrowCircleUp
    case arrowUpward
    /// Material "assistant": the assistant's page, and a confirmation from an app with no glyph.
    case assistant
    case bluetooth
    case bolt
    case call
    case check
    case checkCircle
    case chevronLeft
    case chevronRight
    case close
    case contentCopy
    case contentPaste
    case delete
    case download
    case editSquare
    case error
    case event
    case eyeglasses
    case forum
    /// Material "public"; also a mode glyph.
    case globe
    case graphicEq
    case keyboard
    case lan
    case link
    case linkOff
    case mail
    case menuBook
    case mic
    case micFilled
    case micOff
    case musicNote
    /// Material "near_me": where the phone is, and directions.
    case nearMe
    case networkError
    case notifications
    case noPhotography
    case openInNew
    case person
    case photoCamera
    case power
    case psychology
    case qrCode
    case reply
    case restartAlt
    case settings
    case smartphone
    case sms
    case stop
    /// A wrench: tools Claude used (PARITY B8).
    case tool
    case sync
    case verifiedUser
    case visibility
    case visibilityOff
    case volumeUp
    case wifiOff

    /// Where the glyph comes from.
    enum Source: Hashable {
        /// An SF Symbol, and the one to use if this system lacks it.
        case system(String, fallback: String)
        /// A template image in Assets.xcassets.
        case asset(String)
    }

    var source: Source {
        switch self {
        case .addCircle: return .system("plus.circle", fallback: "plus")
        case .alarm: return .system("alarm", fallback: "clock")
        case .arrowBack: return .system("arrow.left", fallback: "chevron.left")
        case .arrowCircleUp: return .system("arrow.up.circle", fallback: "arrow.up")
        case .arrowUpward: return .system("arrow.up", fallback: "chevron.up")
        case .assistant: return .system("sparkles", fallback: "star")
        case .bluetooth: return .asset("NoxiIconBluetooth")
        case .bolt: return .system("bolt", fallback: "bolt.fill")
        case .call: return .system("phone", fallback: "phone.fill")
        case .check: return .system("checkmark", fallback: "checkmark")
        case .checkCircle: return .system("checkmark.circle", fallback: "checkmark")
        case .chevronLeft: return .system("chevron.left", fallback: "chevron.left")
        case .chevronRight: return .system("chevron.right", fallback: "chevron.right")
        case .close: return .system("xmark", fallback: "xmark")
        case .contentCopy: return .system("doc.on.doc", fallback: "doc")
        case .contentPaste: return .system("doc.on.clipboard", fallback: "doc")
        case .delete: return .system("trash", fallback: "xmark")
        case .download: return .system("arrow.down.to.line", fallback: "arrow.down")
        case .editSquare: return .system("square.and.pencil", fallback: "pencil")
        case .error: return .system("exclamationmark.circle", fallback: "exclamationmark")
        case .event: return .system("calendar", fallback: "calendar")
        case .eyeglasses: return .system("eyeglasses", fallback: "eye")
        case .forum: return .system("bubble.left.and.bubble.right", fallback: "bubble.left")
        case .globe: return .system("globe", fallback: "globe")
        case .graphicEq: return .system("waveform", fallback: "mic")
        case .keyboard: return .system("keyboard", fallback: "textformat")
        case .lan: return .system("network", fallback: "link")
        case .link: return .system("link", fallback: "link")
        case .linkOff: return .asset("NoxiIconLinkOff")
        case .mail: return .system("envelope", fallback: "envelope.fill")
        case .menuBook: return .system("book", fallback: "book")
        case .mic: return .system("mic", fallback: "mic")
        case .micFilled: return .system("mic.fill", fallback: "mic")
        case .micOff: return .system("mic.slash", fallback: "mic")
        case .musicNote: return .system("music.note", fallback: "music.note")
        case .nearMe: return .system("location", fallback: "location.fill")
        case .networkError: return .system("wifi.exclamationmark", fallback: "wifi.slash")
        case .notifications: return .system("bell", fallback: "bell")
        case .noPhotography: return .asset("NoxiIconNoPhotography")
        case .openInNew: return .system("arrow.up.right.square", fallback: "arrow.up.right")
        case .person: return .system("person", fallback: "person.fill")
        case .photoCamera: return .system("camera", fallback: "camera")
        case .power: return .system("power", fallback: "power")
        case .psychology: return .system("brain.head.profile", fallback: "brain")
        case .qrCode: return .system("qrcode", fallback: "qrcode")
        case .reply: return .system("arrowshape.turn.up.left", fallback: "arrow.uturn.left")
        case .restartAlt: return .system("arrow.counterclockwise", fallback: "arrow.clockwise")
        case .settings: return .system("gearshape", fallback: "gear")
        case .smartphone: return .system("iphone", fallback: "iphone.homebutton")
        case .sms: return .system("message", fallback: "bubble.left")
        case .stop: return .system("stop", fallback: "stop.fill")
        case .tool: return .system("wrench", fallback: "wrench.fill")
        case .sync: return .system("arrow.triangle.2.circlepath", fallback: "arrow.clockwise")
        case .verifiedUser: return .system("checkmark.shield", fallback: "shield")
        case .visibility: return .system("eye", fallback: "eye")
        case .visibilityOff: return .system("eye.slash", fallback: "eye")
        case .volumeUp: return .system("speaker.wave.2", fallback: "speaker")
        case .wifiOff: return .system("wifi.slash", fallback: "wifi")
        }
    }

    /// The glyph as a template image; tint it with `foregroundStyle`.
    var image: Image {
        switch source {
        case .asset(let name):
            return Image(name).renderingMode(.template)
        case .system(let name, let fallback):
            return Image(systemName: UIImage(systemName: name) != nil ? name : fallback)
        }
    }
}

/// A glyph in a [size]-point box, as Android's `Icon(…, Modifier.size(size))`: Material Symbols
/// keep a 2/24 margin inside their box, so an SF Symbol is drawn at 20/24 of it to match. Tint it
/// with `foregroundStyle`. Decorative: give the control around it the accessibility label.
struct NoxiIconView: View {
    let icon: NoxiIcon
    var size: CGFloat = 24

    init(_ icon: NoxiIcon, size: CGFloat = 24) {
        self.icon = icon
        self.size = size
    }

    var body: some View {
        Group {
            switch icon.source {
            case .asset:
                icon.image
                    .resizable()
                    .scaledToFit()
                    .frame(width: size, height: size)
            case .system:
                icon.image
                    .resizable()
                    .scaledToFit()
                    .frame(width: size * symbolScale, height: size * symbolScale)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

/// The share of a Material Symbol's 24 box its glyph fills (20 of 24).
let symbolScale: CGFloat = 20.0 / 24.0
