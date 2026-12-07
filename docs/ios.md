# iOS

Swift and SwiftUI, in `ios/`. iPhone with iOS 17 or later. The app has the same screens, settings
and behavior as the Android app; the few differences are listed [below](#differences-from-android).

> **Status.** The iOS app was rebuilt to match the Android app. Its platform-neutral logic
> (`ios/NoxiCore`) is unit-tested on every push, on Linux and macOS. The whole app is built by CI on
> macOS (`.github/workflows/ci.yml`). It has not yet been tested on a physical iPhone. If you
> try it, issues and fixes are welcome.

## Requirements

- A Mac with **Xcode 26** (it includes the iOS 17+ SDK).
- [**XcodeGen**](https://github.com/yonaskolb/XcodeGen): `brew install xcodegen`. The Xcode
  project is generated from `ios/project.yml` and is not committed.
- An Apple ID. A free account can run the app on your own iPhone (the profile lasts 7 days); a
  paid Apple Developer Program membership lasts a year.
- An iPhone with iOS 17 or later, with Developer Mode on (Settings → Privacy & Security →
  Developer Mode). Many features need real hardware: camera, glasses, Bluetooth.

## Build and run

```bash
cd ios
cp Config/Local.example.xcconfig Config/Local.xcconfig   # git-ignored
# edit Config/Local.xcconfig: set DEVELOPMENT_TEAM to your Apple team ID
xcodegen generate
open NoxiVision.xcodeproj
```

In Xcode, pick your iPhone as the destination and press Run. The first build fetches Meta's
[Device Access Toolkit](https://github.com/meta/meta-wearables-dat-ios) (1.1) with Swift Package
Manager.

If Xcode says the bundle id is taken, set your own in `Config/Local.xcconfig`:

```
PRODUCT_BUNDLE_IDENTIFIER = com.example.noxivision
```

### Settings in `Config/Local.xcconfig`

| Setting | Default | What it is |
| --- | --- | --- |
| `DEVELOPMENT_TEAM` | empty | Your Apple team ID (Xcode → Settings → Accounts) |
| `PRODUCT_BUNDLE_IDENTIFIER` | `com.noxideus.noxivision` | The app's bundle id |
| `META_APP_ID` | `0` | Your Meta app id, only for a build registered in Meta's Wearables Developer Center |
| `CLIENT_TOKEN` | `0` | Its client token. Keep both at `0` while you use Developer Mode in Meta AI |

## Tests

The app's logic that doesn't depend on Apple frameworks (settings, modes, the wire protocol, the
wake phrase, directions, connection state) is the `NoxiCore` Swift package. It has unit tests
ported from the Android app's, and runs on macOS and Linux:

```bash
cd ios/NoxiCore
swift test
```

Without a Mac, use Docker: `docker run --rm -v "$PWD":/src -w /src swift:6.2 swift test`.

## Permissions

The app asks for each permission when it first needs it, after a screen that explains why:
camera, microphone and speech recognition, Bluetooth (for the glasses), location, notifications
(for directions found in the background, reminders and the assistant's questions while the app is
away), contacts (when Claude first calls, texts or looks someone up by name), and local network
(iOS asks on its own the first time the app reaches your computer).

## Differences from Android

| | Android | iOS |
| --- | --- | --- |
| "Hey Meta, start Noxi Vision" | On by default with registered glasses; the session goes on after you swipe the app away, so the phrase still finds it | On by default with registered glasses; Meta AI opens the app for the call. The line to Meta AI follows the glasses' Bluetooth link, since iOS reports no state for it |
| "Hey Claude" | Off by default. A keyword spotter, on the phone; keeps listening after you swipe the app away | Off by default. Apple's on-device speech recognizer; listens while the app is open, or in the background during a session. Not after you close the app |
| The phone's own voice | Kokoro, a neural voice on the phone (George, Daniel, Fable, Lewis) | Apple's British male voices. Download an Enhanced or Premium one in iOS Settings → Accessibility → Spoken Content → Voices |
| Directions | Google Maps | Google Maps if installed, Apple Maps otherwise |
| Background directions | Start at once with "Appear on top", else from a notification | From a notification |
| Background page in Settings | Battery and notifications | Not needed |
| Calls | Placed after your yes | After your yes, iOS asks once more; only with the app open |
| Texts | Sent after your yes | After your yes, the Messages composer opens filled in and you send it; only with the app open |
| Media control | Whatever is playing | The Music app only |
| WhatsApp, Instagram and other messages | Read, announced and answered, with notification access | Not possible: iOS gives no app other apps' notifications |
| The phone's key | Android Keystore | Secure Enclave (a software key in the Keychain on the simulator) |

## Code layout

```
ios/
├── project.yml            # XcodeGen spec: targets, packages, settings
├── Config/                # xcconfig files (Local.xcconfig is yours, git-ignored)
├── NoxiCore/              # Swift package: the platform-neutral logic, with tests
└── NoxiVision/
    ├── App/               # app entry, app delegate, permission screens
    ├── Assistant/         # confirmations, phone tools (contacts, calls, texts, reminders, Music)
    ├── Session/           # the session controller and its state
    ├── Features/          # the session screen and the settings pages
    ├── Network/           # channel and Gateway transports, health checks
    ├── Media/             # camera, glasses and "Hey Meta", speech, voices, audio routing, location, maps
    ├── Data/              # settings storage, Keychain, permissions, the phone's key
    ├── UI/                # the Graphite theme, components, icons, splash
    ├── Resources/Fonts/   # IBM Plex Sans, DM Mono (SIL Open Font License)
    └── Info.plist
```
