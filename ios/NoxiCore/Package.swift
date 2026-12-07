// swift-tools-version: 5.9
import PackageDescription

/// The platform-neutral logic of Noxi Vision, ported from the Android app's `core:model` and the pure
/// parts of `core:network`, so the iOS app behaves exactly as Android does. Foundation only: it builds
/// and tests on Linux too.
let package = Package(
    name: "NoxiCore",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "NoxiCore", targets: ["NoxiCore"]),
    ],
    targets: [
        .target(name: "NoxiCore", path: "Sources/NoxiCore"),
        .testTarget(name: "NoxiCoreTests", dependencies: ["NoxiCore"], path: "Tests/NoxiCoreTests"),
    ],
    swiftLanguageVersions: [.v5]
)
