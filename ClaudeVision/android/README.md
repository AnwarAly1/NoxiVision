# VisionClaude for Android

Native Android client for the VisionClaude channel server (`../channel/server.ts`)
and, from Phase 7, the Gateway server (`../server/`). Plan and status:
[docs/PARITY.md](docs/PARITY.md), [docs/PROTOCOL.md](docs/PROTOCOL.md),
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Requirements

- JDK 21 (`org.gradle.java.home` or `JAVA_HOME`)
- Android SDK with build-tools 37.0.0 and platforms `android-37.0` and `android-37.2`;
  `local.properties` with `sdk.dir=...` (not committed)
- Bun, only to run the channel server or its integration test

## Build and test

```sh
./gradlew assembleDebug                       # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest :core:model:test :core:network:test
./gradlew installDebug                        # phone connected with USB debugging on
```

Integration test against the real channel server (starts it with a temporary
`HOME`, so nothing under `~/.claude` is touched):

```sh
./gradlew :core:network:test --tests '*ChannelServerIntegrationTest*' \
  -PchannelServer=$PWD/../channel/server.ts
```

## Connecting the app

1. Run the channel server on the computer (Claude Code starts it from `.mcp.json`,
   or `bun server.ts` in `../channel`). On Linux, `open` must be on `PATH`
   (PROTOCOL §6 Q5).
2. In the app: Settings → host (the computer's LAN IP), port 18790, and the token
   from the dashboard (`http://localhost:18790`). Test, then Connect.
3. Android 17 asks for the local network permission on the first Connect.
