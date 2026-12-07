# Android

Native Kotlin and Jetpack Compose, in `android/`. Android 10 (API 29) or later; arm64 phones and
x86_64 emulators.

## Requirements

- **JDK 21**, through `JAVA_HOME` or `org.gradle.java.home`.
- **Android SDK** with build-tools 37.0.0 and the platforms `android-37.0` and `android-37.2`.
  Android Studio installs them, or `sdkmanager "build-tools;37.0.0" "platforms;android-37.0"
  "platforms;android-37.2"`.
- `android/local.properties` (git-ignored) with the SDK's path:

  ```properties
  sdk.dir=/home/you/Android/Sdk
  ```

- Optional, only for a Meta app registered in the Wearables Developer Center (see
  [Meta glasses](glasses.md)). Without them the app runs in Developer Mode.

  ```properties
  mwdat_application_id=<your Meta app id>
  mwdat_client_token=<your client token>
  ```

## Build and install

```bash
cd android
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug         # onto a phone connected with USB debugging on
```

The first build downloads two models from sherpa-onnx's GitHub releases, checked against
`gradle/verification-metadata.xml`:

- the "Hey Claude" keyword spotter (a few MB),
- Kokoro, the phone's own voice (a 330 MB archive). It makes the APK about 350 MB larger, and lets
  the phone read replies in a natural voice with no network.

To build a release APK, add your own signing config. No keystore is part of the repository.

## Tests

```bash
./gradlew testDebugUnitTest    # every unit test, JVM modules included
./gradlew lintDebug
```

An opt-in integration test runs the transport against the real channel server. It starts the
server with a temporary `HOME`, so nothing under `~/.claude` is touched:

```bash
./gradlew :core:network:test --tests '*ChannelServerIntegrationTest*' \
  -PchannelServer=$PWD/../channel/server.ts
```

Don't run it while Claude Code's channel server is running: both use port 18790.

## Permissions

The app asks for each permission when it first needs it, after a screen that explains why.

| Permission | Asked when | Without it |
| --- | --- | --- |
| Local network (Android 17+) | First Connect | The app can't reach a computer on your Wi-Fi |
| Notifications | First Connect | The session still runs, without its notification |
| Location | First Connect, while location sharing is on | Messages go without the location |
| Camera | First connection with the app open, or Allow camera | Claude can't see; text and voice still work |
| Microphone | First mic tap, or turning on "Hey Claude" | You can still type |
| Nearby devices (Bluetooth) | Switching to the glasses | The glasses can't be used |
| "Appear on top" (a system setting) | Never asked: Settings → Location opens it | Directions found in the background start from a notification |
| Contacts | Claude first looks someone up, or calls or texts them by name; or Settings → Assistant | Claude can call or text numbers only |
| Phone calls | Claude first places a call; or Settings → Assistant | Claude can't call |
| SMS | Claude first sends a text; or Settings → Assistant | Claude can't text |
| "Alarms and reminders" (a system setting) | Never asked: Settings → Assistant opens it | Reminders may ring a few minutes late |
| Notification access (a system setting) | Settings → Assistant → Notification access, after a screen that explains it | Claude can't read or answer your WhatsApp, Instagram and other messages |

Contacts, calls and texts are asked only with the app on screen. If Claude needs one while the app
is away, it says so and asks you to open the app.

## Background sessions

While connected, a foreground service keeps the session alive with the screen off or in another
app. Its notification shows the state and has a **Stop** button.

- The glasses, the microphone and the voice loop keep working.
- The phone camera stops when the app leaves the screen (it would only film a pocket) and starts
  again when you come back.
- With "Hey Meta" (and registered glasses) or "Hey Claude" on, the session goes on even after you
  swipe the app away from Recents, so the phrase still finds it. Stop it from the notification.
- Phone makers' battery managers can stop long sessions. Settings → Background shows whether the
  app is battery-optimized and opens the system page to set it to **Unrestricted**.

## Screen control on and off

Some banking apps refuse to open while an accessibility service such as Noxi Vision's screen
control is on. The **Screen control** Quick Settings tile, or "turn off screen control" said to
Claude, turns it off for real; Android needs no permission for that. To let the tile and Claude
turn it back on, grant the app Android's secure-settings permission once, over USB:

```sh
adb shell pm grant com.noxideus.noxivision android.permission.WRITE_SECURE_SETTINGS
```

Noxi Vision uses it only to add or remove its own service in Android's list of enabled
accessibility services. Revoke it with `pm revoke` and the same arguments. Without it, the tile
opens Android's accessibility settings to turn it on there.

## The phone's voice

Kokoro reads English replies on the phone, offline, in one of four British male voices (George,
Daniel, Fable, Lewis; Settings → Voice → Phone voice). For other languages, the app uses Android's
text-to-speech voice for that language, if one is installed.

## Code layout

```
android/
├── app/                  # the application: activity, navigation, the session service,
│                         # the assistant's phone tools, reminders, message listener, phone key
├── core/
│   ├── model/            # pure Kotlin: settings, modes, wire formats, state
│   ├── network/          # channel and Gateway transports
│   ├── data/             # settings storage, encrypted secrets
│   └── ui/               # the Graphite theme, components, icons
├── feature/
│   ├── session/          # the session screen, its controller, the assistant and its confirmations
│   └── settings/         # the settings pages
├── media/
│   ├── audio/            # speech recognition, voices, the wake word, chimes
│   └── camera/           # CameraX frames and code scanning
├── wearables/            # Meta glasses (Device Access Toolkit 1.1)
├── design/               # design decisions and references
├── docs/                 # ARCHITECTURE, PROTOCOL, PARITY
└── tools/                # wake-word phrase encoder
```

More detail: [android/docs/ARCHITECTURE.md](../android/docs/ARCHITECTURE.md).
