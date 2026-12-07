# Contributing to Noxi Vision

Thanks for your interest. This guide covers how to set up, what to check before a pull request,
and the conventions the code follows.

## Getting started

```bash
git clone https://github.com/YOUR-USERNAME/noxivision.git
cd noxivision
./setup.sh            # installs the channel server; the Gateway, Android and iOS steps are optional
git checkout -b feature/your-change
```

Read [docs/getting-started.md](docs/getting-started.md) for the full setup, and
[docs/architecture.md](docs/architecture.md) for how the parts fit together.

## Repository layout

```text
android/    Kotlin + Jetpack Compose app (modules: app, core/*, feature/*, media, wearables, design)
ios/        Swift + SwiftUI app (NoxiCore package + app target, generated with XcodeGen)
channel/    Bun channel server: the bridge into a running Claude Code session
server/     Node.js Gateway: a standalone server that calls the Claude API
deploy/     Scripts to run the channel server on another machine, with an HTTPS tunnel
brand/      Logo, icons and splash sources
docs/       All documentation
```

## Checks to run before a pull request

The same checks run in CI (`.github/workflows/ci.yml`).

| Part | Command |
| --- | --- |
| Android | `cd android && ./gradlew assembleDebug testDebugUnitTest lintDebug :app:compileReleaseKotlin` |
| iOS core logic | `cd ios/NoxiCore && swift test` (or `docker run --rm -v "$PWD":/src -w /src swift:6.2 swift test`) |
| iOS app | `cd ios && xcodegen generate && xcodebuild -scheme NoxiVision -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build` |
| Channel server | `cd channel && bun install && bun build server.ts --target=bun --outdir /tmp/channel-build` |
| Gateway | `cd server && npm install && npm run build` |

Android needs JDK 21 and the Android SDK (see [docs/android.md](docs/android.md)); the iOS app
needs a Mac with Xcode 26 (see [docs/ios.md](docs/ios.md)).

## Keeping the two apps aligned

The Android and iOS apps have the same screens, settings and behavior. A change to one should
come with the same change to the other, or a note in the pull request saying why not.

- Platform-neutral logic lives in `android/core/*` on Android and in `ios/NoxiCore` on iOS. Its
  unit tests are ported one to one; keep them in step.
- User-facing text is in `android/app/src/main/res/values/strings.xml` and
  `ios/NoxiVision/UI/Components/NoxiStrings.swift`. Use the same wording on both.
- The Meta Wearables Device Access Toolkit (DAT) is new and changes between releases. Don't guess
  method names: check them in Meta's documentation for the version in use (1.1).

## Code style

**Kotlin.** Follow the official Kotlin style. State flows down from view models as `StateFlow`;
UI is stateless Compose. New logic that doesn't need Android goes in a `core` module, with tests.

**Swift.** Swift naming conventions. `@MainActor` observable classes for state, SwiftUI views kept
small. Logic that doesn't need Apple frameworks goes in `NoxiCore`, with tests.

**TypeScript.** ES modules, `const` over `let`, typed code (avoid `any`). In the Gateway, console
output uses the `c` theme from `console-theme.ts`.

## Adding a Gateway skill

1. Create `server/skills/your-skill-name/SKILL.md`:

   ```markdown
   ---
   description: What this skill does
   trigger: keywords that activate it
   ---

   # Your Skill Name

   Instructions for Claude when this skill is active...
   ```

2. Restart the Gateway or call `POST /skills/reload`.

See [docs/gateway-server.md](docs/gateway-server.md) for where else the Gateway looks for skills.

## Pull requests

1. Run the checks above.
2. Update the documentation in `docs/` when behavior changes.
3. Keep commits focused, one logical change each, with a message that says what and why.
4. Open the pull request against `main` with a clear title, a description, and screenshots for UI
   changes (both apps when both change).

## Security

- Never commit API keys, tokens or personal addresses. They belong in git-ignored files:
  `server/.env`, `~/.claude/channels/noxivision/.env`, `deploy/local.env`,
  `ios/Config/Local.xcconfig`, `android/local.properties`.
- Never commit `.mcp.json` (it holds a path on your machine); `.mcp.json.example` is the template.
- Report security issues privately, through GitHub's private vulnerability reporting, not in a
  public issue.

## License

By contributing, you agree that your contributions are licensed under the [MIT License](LICENSE).
Noxi Vision is built on [VisionClaude](https://github.com/mrdulasolutions/visionclaude) by MR Dula
Solutions; the license keeps the original copyright notice.
