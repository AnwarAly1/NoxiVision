# Architecture

```
┌──────────────── phone (Android or iOS) ────────────────┐
│ camera / glasses ─► latest JPEG                         │
│ mic ─► speech recognition (on the phone) ─► text        │      ┌──────────── computer or box ───────────┐
│ mode prompt + location + directions hint                │      │                                        │
│                     │                                   │ WS   │  channel server (Bun) ──► Claude Code  │
│                     └──► transport ─────────────────────┼─────►│   port 18790          (MCP channel)    │
│                          channel (WebSocket)            │      │                                        │
│                          or Gateway (HTTP)              │ HTTP │  or Gateway (Node) ──► Claude API      │
│ reply ◄── speech output: server audio, ElevenLabs,      │◄─────│   + MCP servers + skills               │
│           or the phone's own voice                      │      └────────────────────────────────────────┘
└─────────────────────────────────────────────────────────┘
```

## The pieces

| Folder | What | Stack |
| --- | --- | --- |
| `android/` | The Android app | Kotlin, Jetpack Compose, Hilt, CameraX, sherpa-onnx (wake word, Kokoro voice), Meta DAT 1.1 |
| `ios/` | The iOS app | Swift, SwiftUI, AVFoundation, Speech, CoreLocation, Meta DAT 1.1 |
| `ios/NoxiCore/` | The iOS app's platform-neutral logic, ported from Android's `core:model` | Swift package, Foundation only |
| `channel/` | The channel server: Claude Code's MCP channel and the phone's WebSocket | Bun, MCP SDK |
| `server/` | The Gateway: a standalone server on the Claude API | Node.js, Express, Anthropic SDK, MCP SDK |
| `deploy/` | Hosting the channel and Claude Code on a box, behind a Cloudflare Tunnel | Docker Compose, Caddy, cloudflared |
| `brand/` | The noxi logo and the scripts that make the app icons | SVG, Python |

## One message, end to end (channel mode)

1. The phone keeps the newest camera frame (one per frame interval) as a JPEG.
2. You speak. Speech recognition runs on the phone; after the pause you set (or when you let go
   of the button), the text is final.
3. The app builds the message text: the mode's prompt, your words, a line with the phone's
   location, and a line asking Claude to tag directions.
4. It sends `{id, text, source, image}` over the WebSocket. A frame over 100 KB goes by
   `POST /upload` instead.
5. The channel server saves the picture in its inbox and hands the message to Claude Code as a
   channel event, with the picture's path.
6. Claude reads the picture, uses whatever tools it needs, and calls `reply` (optionally sending
   `thinking` updates first).
7. The server sends the reply to the phone, with an audio URL if it has an ElevenLabs key.
8. The phone shows the reply, takes out a `[navigate: …]` tag if there is one, reads the reply
   aloud, starts Maps for a tag, and opens the microphone again.

The Gateway path differs from step 4 on: the phone posts `{text, images, conversation_id}` to
`/chat`, the Gateway runs the Claude API's tool loop with your MCP servers, and returns the text.
The phone reads it.

## When Claude acts (the assistant)

Between steps 6 and 7, Claude may act:

- **A connector tool** (Gmail, Google Calendar on the Claude account): Claude Code asks permission
  for it, and the channel sends the question to the phone (`confirm`). The phone shows it, reads it
  out and listens; your yes or no (`confirm_answer`) goes back to Claude Code, which runs the tool
  or not.
- **A phone tool** (`call`, `send_text`, `find_contact`, `set_reminder`, `media`, `play_music`,
  `open_app`, `take_photo`, `remember`, `forget`, and on Android `record_video`, `read_screen`,
  `screen_action`, `list_messages`, `reply_message`): the channel sends it to the phone (`action`),
  which asks you first when it reaches someone, runs it, and sends the result back (`action_result`).
- **What Claude knows about the phone**: the phone's `hello` names it, lists its apps and carries
  your notes for Claude (`remember`); the channel puts them before your next message as `[Phone]`
  and `[Memory]` whenever they are new to the session or changed.
- **On Android**, new messages from the apps you chose go to Claude as they arrive (`notice`).

On the hosted box, each request must also be signed by a paired phone. Details:
[channel server → The assistant](channel-server.md#the-assistant) and PROTOCOL §1.8–1.9.

The full protocol, with every frame and status code, is in
[android/docs/PROTOCOL.md](../android/docs/PROTOCOL.md).

## Inside the apps

Both apps have the same structure and the same behavior, listed item by item in
[android/docs/PARITY.md](../android/docs/PARITY.md):

- **Session controller:** one object owns the session: the connection and its banners, the
  transcript, the voice loop (listen → send → speak → listen), hold-to-talk, "Hey Claude" and its
  conversation window, the camera source, codes, location and directions. The screen renders its
  state and sends it user actions.
- **Transports:** `ChannelTransport` (WebSocket with a confirmed handshake, ping, backoff, no
  retry on a rejected token), `GatewayTransport` (`/health` polling, `/chat`, rate limits) and
  `RoutingTransport`, which picks one on each Connect (Auto asks `/health`).
- **Frame sources:** the phone camera, and the glasses through Meta's Device Access Toolkit. Both
  report the same status values and keep only the latest frame.
- **Speech:** recognition on the phone; output through a queue that tries server audio, then
  ElevenLabs, then the phone's own voice.
- **Audio routing:** one audio session that prefers the glasses' microphone when they are the
  source, and ducks other audio while speaking.
- **Settings:** plain settings in preferences, secrets encrypted (Android Keystore, iOS Keychain).

The Android app is split into Gradle modules (`core:model`, `core:network`, `core:data`, `core:ui`,
`feature:session`, `feature:settings`, `media:audio`, `media:camera`, `wearables`, `app`). On iOS,
the same split is folders in one app target, plus the `NoxiCore` package, which mirrors
`core:model` and the pure parts of `core:network` so both apps share their logic and their tests.

## Design

Both apps and the dashboard use the **Graphite** look: a dark graphite ground, a pale steel accent,
IBM Plex Sans for text and DM Mono for figures. The tokens, components and decisions are in
[android/design/](../android/design/).

## History

Noxi Vision is built on [VisionClaude](https://github.com/mrdulasolutions/visionclaude) by MR Dula
Solutions (MIT): the iOS app, the Gateway and the channel server that connected Meta glasses and
the iPhone camera to Claude. Noxi Vision added the native Android app, the Graphite design,
"Hey Claude", on-device voices, location and directions, hosting on a box, and rebuilt the iOS app
to match the Android one.
The original plan is kept in [history/visionclaude-plan.md](history/visionclaude-plan.md).
