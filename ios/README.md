# Noxi Vision for iOS

The iOS app: Swift and SwiftUI, iPhone with iOS 17 or later. Same screens, settings and behavior
as the Android app.

```bash
cd ios
cp Config/Local.example.xcconfig Config/Local.xcconfig   # set DEVELOPMENT_TEAM
xcodegen generate
open NoxiVision.xcodeproj
```

The platform-neutral logic is the `NoxiCore` Swift package, with unit tests that also run on
Linux: `cd NoxiCore && swift test`.

## Documentation

- [Building, testing and the differences from Android](../docs/ios.md)
- [Using the app](../docs/using-the-app.md)
- [Meta glasses](../docs/glasses.md)
- [All documentation](../docs/README.md)
