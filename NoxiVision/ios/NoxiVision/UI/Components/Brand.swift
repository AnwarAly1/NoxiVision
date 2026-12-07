import SwiftUI

/// The logo image's own proportions (NoxiVision/brand/noxivision-logo.png, 1535 × 1024).
let noxiLogoAspect: CGFloat = 1535.0 / 1024.0

/// The mark's proportions (the ∞ and the mascot without the wordmark, 1308 × 697).
let noxiMarkAspect: CGFloat = 1308.0 / 697.0

/// The Noxi Vision logo, the ∞ and its mascot above the wordmark, [width] wide in its own colours
/// (asset `NoxiLogo`). It names the app for VoiceOver unless [decorative], where the name is written
/// next to it. Its orange appears only here, in the app icon and in the splash (DESIGN.md §12).
struct NoxiLogo: View {
    let width: CGFloat
    var decorative: Bool

    init(width: CGFloat, decorative: Bool = false) {
        self.width = width
        self.decorative = decorative
    }

    var body: some View {
        let image = Image("NoxiLogo")
            .resizable()
            .interpolation(.high)
            .aspectRatio(noxiLogoAspect, contentMode: .fit)
            .frame(width: width, height: width / noxiLogoAspect)
        if decorative {
            image.accessibilityHidden(true)
        } else {
            image.accessibilityLabel(NoxiStrings.brandName)
        }
    }
}

/// The mark alone (asset `NoxiMark`): the ∞ and the mascot, no words, [width] wide.
struct NoxiMark: View {
    let width: CGFloat
    var decorative: Bool

    init(width: CGFloat, decorative: Bool = true) {
        self.width = width
        self.decorative = decorative
    }

    var body: some View {
        let image = Image("NoxiMark")
            .resizable()
            .interpolation(.high)
            .aspectRatio(noxiMarkAspect, contentMode: .fit)
            .frame(width: width, height: width / noxiMarkAspect)
        if decorative {
            image.accessibilityHidden(true)
        } else {
            image.accessibilityLabel(NoxiStrings.brandName)
        }
    }
}

/// The installed version name (`CFBundleShortVersionString`, project.yml `MARKETING_VERSION`).
var noxiAppVersion: String? {
    Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String
}

/// Who made the app and on what (Android Settings `AboutFooter`): the logo, the version, the notice.
struct AboutFooter: View {
    var body: some View {
        VStack(spacing: 6) {
            NoxiLogo(width: 120)
                .padding(.bottom, 4)
            if let version = noxiAppVersion {
                Text(NoxiStrings.aboutVersion(version))
                    .noxiText(.caption)
                    .foregroundStyle(Graphite.label3)
            }
            Text(NoxiStrings.aboutNotice)
                .noxiText(.caption)
                .foregroundStyle(Graphite.label3)
                .multilineTextAlignment(.center)
                .padding(.top, 4)
                .padding(.horizontal, 16)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 8)
    }
}
