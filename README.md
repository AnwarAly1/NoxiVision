<p align="center">
<img src="docs/images/readme/hero.png" alt="Noxi Vision: let Claude see the world through your eyes. Three phones show an answer about a heat pump, a call waiting for a yes, and a photo taken with the glasses." width="100%" />
</p>

<p align="center">
<sub>Built on <a href="https://github.com/mrdulasolutions/visionclaude">VisionClaude</a> by MR Dula Solutions</sub>
</p>

<p align="center">
<img src="https://img.shields.io/badge/Claude_Code-channel-37393F?style=flat-square&logo=anthropic&logoColor=white" alt="Claude Code channel" />
<img src="https://img.shields.io/badge/Android-Kotlin-37393F?style=flat-square&logo=android&logoColor=white" alt="Android, Kotlin" />
<img src="https://img.shields.io/badge/iOS-Swift-37393F?style=flat-square&logo=apple&logoColor=white" alt="iOS, Swift" />
<img src="https://img.shields.io/badge/Meta_glasses-DAT_1.1-37393F?style=flat-square" alt="Meta glasses, DAT 1.1" />
<img src="https://img.shields.io/badge/license-MIT-37393F?style=flat-square" alt="MIT license" />
</p>

---

**Noxi Vision** turns your phone, or Meta glasses, into Claude's eyes and ears. Point the camera
at something and ask out loud. Claude sees the picture, answers in a voice, and can use every MCP
tool and skill of your Claude Code session: "What is this part?", "Read me this label", "Email
this receipt to my accountant", "Take me to the nearest pharmacy".

<p align="center">
<img src="docs/images/readme/demo.gif" alt="A conversation step by step: point and ask, talk, Claude looks, the answer is read aloud, a call waits for your yes, and a photo taken with the glasses goes to the gallery." width="820" />
</p>

```text
 Phone or Meta glasses ──► channel server (on your computer) ──► Claude Code
   camera, voice, location      WebSocket, port 18790              your tools and skills
```

## Contents

- [What's new](#whats-new)
- [Features](#features)
- [Screenshots](#screenshots)
- [How it works](#how-it-works)
- [Quick start](#quick-start)
- [The apps](#the-apps)
- [The servers](#the-servers)
- [Settings at a glance](#settings-at-a-glance)
- [Repository layout](#repository-layout)
- [Documentation](#documentation)
- [Development](#development)
- [Versions](#versions)
- [Credits and license](#credits-and-license)

## What's new

December 2026: Noxi Vision becomes an assistant that does things for you, not only one that answers.

- **The assistant:** email and calendar, calls and texts by name, reminders, your WhatsApp and
  Instagram messages read out and answered. Nothing goes out before you say yes.
- **Photos and videos with the glasses**, saved in the phone's gallery.
- **Apps and music by name:** "open Spotify", "play some jazz".
- **Screen control** (Android): Claude writes the WhatsApp message you dictate and sends it once you
  confirm. A Quick Settings tile turns it off for a banking app, and back on after.
- **Memory:** "remember that I like my coffee black". Claude keeps it for every conversation.
- **Start without touching the phone:** "Hey Meta, start Noxi Vision" from the glasses, or "Hi
  Bixby, open Noxi Vision". The app listens at once and closes itself when you're done.
- **Quiet after handing over:** once music plays or another app opens, Claude stops talking and
  the microphone stays closed.
- **Clear glasses errors:** each update error says which update and where, and **Update in Meta
  AI** opens the right page.
- **Use it anywhere:** an always-on box behind a Cloudflare Tunnel, phones paired with a key.

## Features

### See

- The phone's camera, or the camera of Ray-Ban Meta / Oakley Meta glasses through Meta's Wearables
  Device Access Toolkit.
- The latest frame goes with each message, at the interval and JPEG quality you choose.
- Reads QR codes and barcodes (QR, EAN, UPC, Code 128/39, PDF417, Aztec, Data Matrix): copy them,
  send them, or let QR Scanner mode send each one to Claude.
- **Photos and videos with the glasses:** "take a picture of this", "film this for 30 seconds".
  They go into the phone's gallery (Pictures and Movies, Noxi Vision). Videos have no sound yet.
- **Glasses errors that say what to do:** not found, folded, too hot, battery low, or an update.
  For an update, **Update in Meta AI** opens the right page: the glasses' software, or Noxi
  Vision's part on the glasses (App connections).

### Talk

- Tap to talk, or hold to talk as long as you like. Interrupt Claude by tapping while it speaks.
- Hands-free conversation: after each reply the microphone opens again.
- **"Hey Meta, start Noxi Vision"**: the glasses call the app. Nothing on the phone listens until
  then, and the camera runs only during a conversation. It needs a Wearables Developer Center
  project ([Meta glasses](docs/glasses.md)), and Meta AI doesn't offer it in every country.
- **Opening the app listens** (Android): by its icon, or "Hi Bixby, open Noxi Vision" or "Hey
  Google, open Noxi Vision". When you're done it closes itself, so nothing runs until the next time.
  Touch the screen and it stays open.
- **Quiet after handing over** (Android): once Claude starts music, opens an app, places a call or
  opens WhatsApp, it doesn't talk over it or listen again. Its last words show on the screen.
- **"Hey Claude"**: start talking without touching the phone or wearing the glasses. Off by
  default: the phone's microphone listens all the time, which costs battery.
- Speech recognition on the phone, in English, French or Arabic.
- Replies read aloud by ElevenLabs (10 voices), the channel server's voice, or the phone's own
  offline voice: Kokoro on Android, Apple's voices on iOS.
- With glasses: their microphone and speakers, the phone stays in your pocket.
- Type instead of talking whenever you want.

### Do

- **Claude Code's full power:** every MCP server, skill and project file of the session the channel
  runs in.
- **Modes:** nine built-in (General, Mechanic, HVAC, Plumber, Electrician, QR Scanner, Inventory,
  Safety, Documents), and your own, with icon, color and instructions.
- **Location:** each message can tell Claude where you are, how fast you move and where you head.
- **Directions:** "Take me to …" starts turn-by-turn navigation in Google Maps (or Apple Maps on
  iOS) once Claude has answered.
- **Assistant:** email and calendar through your Claude account's Gmail and Google Calendar
  connectors; calls, texts, contacts, reminders and music on the phone; on Android, your WhatsApp,
  Instagram and other messages read out and answered. Nothing reaches anyone before you say yes,
  aloud or with a tap: the phone shows and reads exactly what would go out.
- **Calls by name:** "call Sara" finds the contact and asks "phone or WhatsApp?". Numbers are never
  read aloud.
- **Apps and music:** Claude knows the apps on your phone and opens them by name. "Play some jazz"
  searches your music app and plays it.
- **Screen control** (Android, off until you turn it on): Claude reads the screen and acts in other
  apps. A WhatsApp message is checked with you first, then typed where you can see it and sent. A
  Quick Settings tile, or "turn off screen control", turns it off for apps that refuse it, such as
  a bank's, and back on after.
- **Memory:** tell Claude to remember a preference, your usual music app or how you like your
  answers, and every later conversation starts with it. "Forget that" removes it.

### Connect

- **Channel mode:** the phone talks to your Claude Code session.
- **Gateway mode:** a standalone server on the Claude API with your API key, MCP servers and
  skills, for when Claude Code isn't running.
- **Auto** finds out which server answers. Reconnects by itself, with clear banners when something
  needs you.
- **Anywhere:** run Claude Code and the channel on an always-on box behind a Cloudflare Tunnel, and
  use the app on mobile data. Only phones paired with the box get in, each with a key kept in its
  secure hardware.
- **Background sessions:** keep talking with the screen off (Android) or the app in the background.

### Look and feel

- The same Graphite design on Android, iOS and the server's dashboard.
- Every permission asked when first needed, after a screen that says why.
- Secrets stored encrypted on the phone. No accounts, no analytics.

## Screenshots

The app's own screens, drawn from its code with sample data
([how they are made](brand/readme_images.py)).

<table>
<tr>
<td align="center" width="33%"><img src="docs/images/readme/screen-ready.png" alt="The camera view, ready, with quick questions above the controls" width="250" /><br><sub><b>Point</b> the phone or the glasses</sub></td>
<td align="center" width="33%"><img src="docs/images/readme/screen-listening.png" alt="Listening: the words appear as they are spoken" width="250" /><br><sub><b>Ask</b>: your words appear as you speak</sub></td>
<td align="center" width="33%"><img src="docs/images/readme/screen-answer.png" alt="Claude's answer about the heat pump's model number" width="250" /><br><sub><b>The answer</b>, read aloud and shown</sub></td>
</tr>
<tr>
<td align="center"><img src="docs/images/readme/screen-confirm-email.png" alt="An email to send, waiting for a yes" width="250" /><br><sub><b>Email</b>: exactly what goes out, before it does</sub></td>
<td align="center"><img src="docs/images/readme/screen-confirm-call.png" alt="Call Sara Martin: phone call or WhatsApp" width="250" /><br><sub><b>Calls</b> by name: phone or WhatsApp?</sub></td>
<td align="center"><img src="docs/images/readme/screen-confirm-text.png" alt="A text message to send, waiting for a yes" width="250" /><br><sub><b>Texts</b>: say yes, or tap</sub></td>
</tr>
<tr>
<td align="center"><img src="docs/images/readme/screen-glasses-photo.png" alt="A photo taken with the glasses and saved in the gallery" width="250" /><br><sub><b>Glasses</b>: photos and videos to your gallery</sub></td>
<td align="center"><img src="docs/images/readme/screen-wake.png" alt="Resting: the app waits to be called" width="250" /><br><sub><b>Resting</b> until you call it</sub></td>
<td align="center"><img src="docs/images/readme/settings-voice.png" alt="Voice settings: Hey Meta, Listen when opened, Hey Claude" width="250" /><br><sub><b>Hands-free</b>: Hey Meta, Bixby, Hey Claude</sub></td>
</tr>
<tr>
<td align="center"><img src="docs/images/readme/settings-index.png" alt="Settings: server, modes, camera, glasses, voice, location, assistant, background" width="250" /><br><sub><b>Settings</b>, one page each</sub></td>
<td align="center"><img src="docs/images/readme/settings-assistant.png" alt="Assistant settings: contacts, calls, texts, reminders, messages" width="250" /><br><sub><b>Assistant</b>: what Claude may do</sub></td>
<td align="center"><img src="docs/images/readme/settings-modes.png" alt="Modes: General, Mechanic, HVAC, Plumber, Electrician and more" width="250" /><br><sub><b>Modes</b> for the job, and your own</sub></td>
</tr>
</table>

## How it works

```mermaid
flowchart LR
    subgraph You["You"]
        G["Meta glasses<br/>camera, mic, speakers"]
        P["Phone app<br/>speech, camera, location, actions"]
    end
    subgraph Computer["Your computer, or an always-on box"]
        C["Channel server<br/>port 18790"]
        CC["Claude Code<br/>your MCP tools and skills"]
    end
    G <--> P
    P <-->|"WebSocket: words, picture, place"| C
    C <--> CC
```

1. **The phone** turns your speech into text on the device, adds the mode's instructions, the
   latest camera frame and your location, and sends the message.
2. **The channel server**, which Claude Code runs as an MCP channel, hands the message and the
   picture to your Claude Code session.
3. **Claude** looks at the picture, uses whatever tools it needs, and answers with the channel's
   `reply` tool.
4. **The phone** reads the reply aloud, starts directions if Claude gave some, and listens again.

The [Gateway](docs/gateway-server.md) replaces steps 2 and 3 with its own call to the Claude API.
More in [Architecture](docs/architecture.md).

## Quick start

You need [Claude Code](https://claude.com/claude-code), [Bun](https://bun.sh), and the tools to
build one of the apps (see [The apps](#the-apps)).

```bash
git clone <your clone URL> noxivision
cd noxivision
./setup.sh                 # checks tools, installs the channel, writes .mcp.json
claude --dangerously-load-development-channels "server:noxivision"
```

Open <http://localhost:18790> on the computer for the address and the **channel token**. Then
in the app: Settings → Server → address, port `18790`, token → **Test connection** → **Connect**.

The full walkthrough, with the manual steps: **[Getting started](docs/getting-started.md)**.

## The apps

There are no store releases: build the app for your phone.

| | Android | iOS |
| --- | --- | --- |
| Phone | Android 10 or later | iPhone, iOS 17 or later |
| Build on | Linux, macOS or Windows: JDK 21, Android SDK | A Mac with Xcode 26 and XcodeGen |
| Build and install | `cd android && ./gradlew installDebug` | `cd ios && xcodegen generate`, then Run in Xcode |
| Guide | [docs/android.md](docs/android.md) | [docs/ios.md](docs/ios.md) |

Both apps have the same screens and settings. The iOS app was rebuilt to match the Android one;
it is built and its logic tested by CI, but it has not yet been run on an iPhone (see
[iOS](docs/ios.md)). Some newer features are Android-only for now: glasses videos, screen control,
WhatsApp calls, listening when opened, staying quiet after handing over, and the separate update
errors. [PARITY.md](android/docs/PARITY.md) lists every difference.

For the glasses, turn on Developer Mode in the Meta AI app and connect them from Settings →
Glasses: [Meta glasses](docs/glasses.md).

## The servers

| | [Channel server](docs/channel-server.md) | [Gateway](docs/gateway-server.md) |
| --- | --- | --- |
| Folder | `channel/` | `server/` |
| Runs | Inside Claude Code, as its `noxivision` MCP server | On its own: `npm start` |
| Claude | Your Claude Code session (your subscription) | The Claude API (your API key, billed per use) |
| Tools | Everything in the session | MCP servers from a config file, `SKILL.md` skills |
| Needs | Bun | Node.js 20+, `ANTHROPIC_API_KEY` |

Both listen on port **18790**, so run one at a time. To reach Claude from anywhere, see
[Hosting](docs/hosting.md).

<p align="center">
<img src="docs/images/dashboard-screenshot.png" alt="The channel server's dashboard: status, the channel token (hidden), and how to connect the phone" width="420" /><br>
<sub>The channel server's dashboard at <code>http://localhost:18790</code>: the address and token the app needs.</sub>
</p>

## Settings at a glance

| In the app | |
| --- | --- |
| Server | Address, port, HTTPS, channel token, server type (Auto / Channel / Gateway), Gateway key |
| Modes | Active mode, built-in modes shown, your own modes |
| Camera | Phone or glasses, frame interval, JPEG quality |
| Glasses | Connect via Meta AI, status, **Update in Meta AI** when an update is needed, setup help |
| Voice | Language, pause before sending, "Hey Meta", "Listen when opened", "Hey Claude", phone voice, ElevenLabs key and voice |
| Assistant | Contacts, calls, texts, reminders, screen control, notification access, messages read out, what is always allowed |
| Location | Share location, directions |
| Background | Battery and notifications (Android) |

| On the computer | |
| --- | --- |
| `.mcp.json` | Where Claude Code finds the channel server (copy `.mcp.json.example`) |
| `~/.claude/channels/noxivision/` | The channel token, the dashboard's settings, the phone's pictures |
| `NOXIVISION_PORT`, `NOXIVISION_TOKEN`, `ELEVENLABS_API_KEY` | Channel server environment ([all of them](docs/channel-server.md#settings)) |
| `server/.env` | The Gateway's API key, model, gateway key ([all of them](docs/gateway-server.md#settings-serverenv)) |

Details of every setting: [Using the app](docs/using-the-app.md#settings).

## Repository layout

```text
noxivision/
├── android/          # the Android app (Kotlin, Compose)          → docs/android.md
├── ios/              # the iOS app (Swift, SwiftUI) and NoxiCore  → docs/ios.md
├── channel/          # the channel server for Claude Code (Bun)   → docs/channel-server.md
├── server/           # the Gateway (Node.js, Claude API)          → docs/gateway-server.md
├── deploy/           # hosting on an always-on box                → docs/hosting.md
├── brand/            # logo, icons, splash design, the README's pictures, generator scripts
├── docs/             # the documentation (docs/history: VisionClaude's original plan)
├── setup.sh          # interactive installer
├── .mcp.json.example # Claude Code's MCP config for the channel
└── .github/workflows # CI: Android, iOS, NoxiCore, channel, Gateway
```

## Documentation

| | |
| --- | --- |
| [Getting started](docs/getting-started.md) | From clone to first conversation |
| [Using the app](docs/using-the-app.md) | Every screen and setting |
| [Android](docs/android.md) · [iOS](docs/ios.md) | Building, installing, platform notes |
| [Meta glasses](docs/glasses.md) | Pairing, Developer Mode, registration |
| [Channel server](docs/channel-server.md) · [Gateway](docs/gateway-server.md) | Server reference |
| [Hosting](docs/hosting.md) | An always-on box with HTTPS |
| [Troubleshooting](docs/troubleshooting.md) | Banners, errors, fixes |
| [Architecture](docs/architecture.md) | How it fits together |

## Development

```bash
# Android: build, unit tests, lint
cd android && ./gradlew assembleDebug testDebugUnitTest lintDebug

# iOS logic (macOS or Linux, or `docker run --rm -v "$PWD":/src -w /src swift:6.2 swift test`)
cd ios/NoxiCore && swift test

# iOS app (macOS)
cd ios && xcodegen generate && xcodebuild -scheme NoxiVision -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build

# Channel server: unit tests
cd channel && bun test

# Gateway
cd server && npm install && npm run build
```

CI runs all of these on every push ([.github/workflows/ci.yml](.github/workflows/ci.yml)). See
[CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.

## Versions

| | |
| --- | --- |
| Android app | 0.1.0 (Android 10 or later) |
| iOS app | 1.0.0 (iOS 17 or later) |
| Channel server · Gateway | 1.0.0 · 1.0.0 |
| Meta Wearables Device Access Toolkit | 1.1.0 on both apps |
| Claude Code | 2.1.323 or later, for confirmations on the phone |
| Toolchain | Kotlin 2.4.21, Android Gradle Plugin 9.5.3, JDK 21 · Xcode 26, Swift 6.2 · Bun · Node.js 20+ |

## Credits and license

Noxi Vision is built on **[VisionClaude](https://github.com/mrdulasolutions/visionclaude)** by
**[MR Dula Solutions](https://github.com/mrdulasolutions)**, released under the MIT license.
VisionClaude connected Meta glasses and the iPhone camera to Claude, with the Gateway and the
Claude Code channel. Noxi Vision adds the native Android app, the Graphite design, "Hey Claude",
on-device voices, location and directions, hosting, and an iOS app rebuilt to match Android.

MIT, as VisionClaude: see [LICENSE](LICENSE), which keeps the original copyright notice.

Fonts: IBM Plex Sans and DM Mono, under the SIL Open Font License. On-device models:
[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0) and Kokoro.

## Disclaimer

This project is not affiliated with, endorsed by, or officially connected to Anthropic, PBC, Meta
Platforms, Inc., or ElevenLabs, Inc. Claude is a trademark of Anthropic. Meta, Ray-Ban, Oakley and
the Meta Wearables Device Access Toolkit are trademarks of their owners. ElevenLabs is a trademark of
ElevenLabs, Inc. Using the Device Access Toolkit means accepting the
[Meta Wearables Developer Terms](https://wearables.developer.meta.com/terms) and
[Acceptable Use Policy](https://wearables.developer.meta.com/acceptable-use-policy).
