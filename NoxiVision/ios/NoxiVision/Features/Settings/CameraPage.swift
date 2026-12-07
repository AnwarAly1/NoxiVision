import NoxiCore
import SwiftUI

/// Camera (Android `CameraContent`, PARITY H12, J4): which camera Claude sees through, how it is
/// doing, and how often and how well it keeps a picture.
struct CameraPage: View {
    @ObservedObject var model: SettingsModel

    var body: some View {
        let camera = model.camera
        let glassesActive = model.source == .glasses
        GroupedSection(SettingsStrings.cameraSource) {
            SegmentedControl(
                options: FrameSourceType.allCases,
                selected: model.source,
                onSelect: { model.onSourceSelected($0) },
                label: { $0 == .glasses ? SettingsStrings.sourceGlasses : SettingsStrings.sourcePhone },
                icon: { $0 == .glasses ? .eyeglasses : .smartphone }
            )
            NoxiCard {
                ListRow(
                    glassesActive ? SettingsStrings.cameraGlasses : SettingsStrings.cameraPhone,
                    trailing: AnyView(StatusValue(model.cameraStatus.statusColor, frameStatusLabel(model.cameraStatus)))
                )
            }
        }
        GroupedSection(SettingsStrings.cameraFrames, footer: SettingsStrings.cameraHelp) {
            NoxiCard {
                let interval = FrameConfig.frameIntervalRangeMs
                SliderSetting(
                    label: SettingsStrings.cameraInterval,
                    value: SettingsStrings.cameraIntervalValue(Double(camera.frameIntervalMs) / 1000),
                    position: Double(camera.frameIntervalMs),
                    range: Double(interval.lowerBound)...Double(interval.upperBound),
                    steps: stepsBetween(interval.lowerBound, interval.upperBound, FrameConfig.frameIntervalStepMs),
                    onChange: { model.onFrameIntervalChange(Int64($0.rounded())) },
                    onChangeFinished: { model.saveCamera() }
                )
                RowDivider()
                let quality = FrameConfig.jpegQualityRange
                SliderSetting(
                    label: SettingsStrings.cameraQuality,
                    value: SettingsStrings.cameraQualityValue(camera.jpegQuality),
                    position: Double(camera.jpegQuality),
                    range: Double(quality.lowerBound)...Double(quality.upperBound),
                    steps: stepsBetween(
                        Int64(quality.lowerBound),
                        Int64(quality.upperBound),
                        Int64(FrameConfig.jpegQualityStep)
                    ),
                    onChange: { model.onJpegQualityChange(Int($0.rounded())) },
                    onChangeFinished: { model.saveCamera() }
                )
            }
        }
    }
}
