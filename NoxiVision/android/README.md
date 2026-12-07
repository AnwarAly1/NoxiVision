# Noxi Vision for Android

The Android app: Kotlin and Jetpack Compose, Android 10 or later.

```bash
cd android
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug         # onto a phone connected with USB debugging on
./gradlew testDebugUnitTest    # every unit test
```

You need JDK 21, the Android SDK (build-tools 37.0.0, platforms `android-37.0` and
`android-37.2`) and `local.properties` with `sdk.dir=...`.

## Documentation

- [Building, testing and the module layout](../docs/android.md)
- [Using the app](../docs/using-the-app.md)
- [Meta glasses](../docs/glasses.md)
- [All documentation](../docs/README.md)

Design notes for this app: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) (the design and its
decisions), [docs/PROTOCOL.md](docs/PROTOCOL.md) (the wire protocol with the servers),
[docs/PARITY.md](docs/PARITY.md) (the behaviors carried over from the original iOS app) and
[design/](design/README.md) (the Graphite visual design).
