import SwiftUI

/// How to set up the Meta glasses (Android `GlassesSetupScreen`, PARITY H13; the old iOS setup
/// sheet): the prerequisites, pairing, Developer Mode, connecting here, then troubleshooting, each
/// with its links.
struct GlassesSetupScreen: View {
    let onClose: () -> Void

    var body: some View {
        PageScaffold(SettingsStrings.glassesSetupTitle, onBack: onClose) {
            SetupHeader()
            NoxiCard {
                Text(SettingsStrings.glassesSetupVerification)
                    .noxiText(.supporting)
                    .foregroundStyle(Graphite.ink)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(16)
            }
            SetupGroup(
                SettingsStrings.glassesSetupPrerequisites,
                links: [(SettingsStrings.glassesSetupLinkMetaAI, GlassesLinks.metaAIAppStore)]
            ) {
                SetupBullet(SettingsStrings.glassesSetupPreGlasses)
                SetupBullet(SettingsStrings.glassesSetupPreMetaAI)
                SetupBullet(SettingsStrings.glassesSetupPrePaired)
            }
            SetupGroup(SettingsStrings.glassesSetupStep1) {
                SetupStep(1, SettingsStrings.glassesSetupStepOpenMetaAI)
                SetupStep(2, SettingsStrings.glassesSetupStepSignIn)
                SetupStep(3, SettingsStrings.glassesSetupStepPair)
                SetupStep(4, SettingsStrings.glassesSetupStepUpdate)
            }
            SetupGroup(SettingsStrings.glassesSetupStep2) {
                SetupStep(5, SettingsStrings.glassesSetupStepAppInfo)
                SetupStep(6, SettingsStrings.glassesSetupStepDevMode)
            }
            SetupGroup(SettingsStrings.glassesSetupStep3) {
                SetupStep(7, SettingsStrings.glassesSetupStepReturn)
                SetupStep(8, SettingsStrings.glassesSetupStepConnect)
                SetupStep(9, SettingsStrings.glassesSetupStepSource)
                SetupStep(10, SettingsStrings.glassesSetupStepCamera)
                SetupStep(11, SettingsStrings.glassesSetupStepDone)
            }
            SetupGroup(
                SettingsStrings.glassesSetupTroubleshooting,
                links: [
                    (SettingsStrings.glassesSetupLinkDocs, GlassesLinks.datDocs),
                    (SettingsStrings.glassesSetupLinkForum, GlassesLinks.datForum),
                ]
            ) {
                SetupBullet(SettingsStrings.glassesSetupTroubleNotFound)
                SetupBullet(SettingsStrings.glassesSetupTroubleRefused)
                SetupBullet(SettingsStrings.glassesSetupTroubleUpdate)
                SetupBullet(SettingsStrings.glassesSetupTroubleLost)
            }
        }
    }
}

private struct SetupHeader: View {
    var body: some View {
        HStack(spacing: 16) {
            IconTile(.eyeglasses, tint: Graphite.ink, container: Graphite.surface, size: 56, iconSize: 28, radius: Radius.tile)
            VStack(alignment: .leading, spacing: 2) {
                Text(SettingsStrings.glassesSetupHeading)
                    .noxiText(.heading)
                    .foregroundStyle(Graphite.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(SettingsStrings.glassesSetupSubheading)
                    .noxiText(.supporting)
                    .foregroundStyle(Graphite.label2)
            }
        }
    }
}

/// One part of the setup: its name above a card of steps, then its links as tinted pills.
private struct SetupGroup<Content: View>: View {
    let title: String
    let links: [(String, String)]
    let content: Content
    @Environment(\.openURL) private var openURL

    init(_ title: String, links: [(String, String)] = [], @ViewBuilder content: () -> Content) {
        self.title = title
        self.links = links
        self.content = content()
    }

    var body: some View {
        GroupedSection(title) {
            NoxiCard {
                VStack(alignment: .leading, spacing: 12) {
                    content
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
            }
            ForEach(links.indices, id: \.self) { index in
                let (label, link) = links[index]
                PillButton(label, small: true, icon: .openInNew) {
                    if let url = URL(string: link) { openURL(url) }
                }
            }
        }
    }
}

private struct SetupBullet: View {
    let text: String

    init(_ text: String) {
        self.text = text
    }

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Circle()
                .fill(Graphite.label3)
                .frame(width: 6, height: 6)
                .padding(.top, 9)
                .accessibilityHidden(true)
            Text(text)
                .noxiText(.body)
                .foregroundStyle(Graphite.ink)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

private struct SetupStep: View {
    let number: Int
    let text: String

    init(_ number: Int, _ text: String) {
        self.number = number
        self.text = text
    }

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Text(String(number))
                .noxiText(NoxiTextStyle.captionStrong.weight(.semibold))
                .foregroundStyle(Graphite.ink)
                .frame(width: 28, height: 28)
                .background(Graphite.surface2, in: Circle())
            Text(text)
                .noxiText(.body)
                .foregroundStyle(Graphite.ink)
                .padding(.top, 2)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityElement(children: .combine)
    }
}
