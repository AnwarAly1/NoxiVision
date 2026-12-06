# Noxi Vision for Android

Native Android client for the Noxi Vision channel server (`../channel/server.ts`)
and, from Phase 7, the Gateway server (`../server/`). Plan and status:
[docs/PARITY.md](docs/PARITY.md), [docs/PROTOCOL.md](docs/PROTOCOL.md),
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Requirements

- JDK 21 (`org.gradle.java.home` or `JAVA_HOME`)
- Android SDK with build-tools 37.0.0 and platforms `android-37.0` and `android-37.2`;
  `local.properties` with `sdk.dir=...` (not committed)
- Bun, only to run the channel server or its integration test

## Build and test

The first build downloads two models from sherpa-onnx's GitHub releases, checked against
`gradle/verification-metadata.xml`: the "Hey Claude" keyword spotter (a few MB) and Kokoro, the
phone's own voice (a 330 MB archive). Kokoro makes the APK about 354 MB larger (ARCHITECTURE.md
§6.4).

```sh
./gradlew assembleDebug                       # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest                   # every unit test, JVM modules included
./gradlew installDebug                        # phone connected with USB debugging on
```

Integration test against the real channel server (starts it with a temporary
`HOME`, so nothing under `~/.claude` is touched):

```sh
./gradlew :core:network:test --tests '*ChannelServerIntegrationTest*' \
  -PchannelServer=$PWD/../channel/server.ts
```

## Connecting the app

1. Use the channel server that Claude Code starts: the `noxivision` MCP server
   from the repo's `.mcp.json` (copy `.mcp.json.example`) already listens on port
   18790, and it is the one that passes your messages to Claude. For Claude to
   receive them, start Claude Code from the repo root with the channel loaded
   (see `../README.md`):
   `claude --dangerously-load-development-channels "server:noxivision"`.
   Run `bun server.ts` in `../channel` yourself only when Claude Code is not
   running (connection tests only: nobody reads the messages); two servers
   cannot share port 18790. On Linux, `open` must be on `PATH` (PROTOCOL §6 Q5).
2. In the app: Settings → host (the computer's LAN IP), port 18790, and the token
   from the dashboard (`http://localhost:18790`). Test, then Connect. The app
   reconnects by itself when Claude Code restarts.
3. Android 17 asks for the local network permission on the first Connect. The first Connect also
   asks for notifications and the location: each message tells Claude where the phone is, and
   "Take me to …" starts directions in Google Maps (Settings → Location; ARCHITECTURE.md §6.7).
