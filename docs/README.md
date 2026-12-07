# Noxi Vision documentation

Start with [Getting started](getting-started.md): it takes you from a fresh clone to talking to
Claude from your phone in about ten minutes.

| Guide | What it covers |
| --- | --- |
| [Getting started](getting-started.md) | Install, run the channel server with Claude Code, connect a phone |
| [Using the app](using-the-app.md) | The session screen, modes, voice, "Hey Claude", codes, location and directions, every setting |
| [Android](android.md) | Build and install the Android app, permissions, background sessions, battery |
| [iOS](ios.md) | Build and install the iOS app with Xcode, signing, what differs from Android |
| [Meta glasses](glasses.md) | Pair Ray-Ban / Oakley Meta glasses, Developer Mode, register the app with Meta AI |
| [Channel server](channel-server.md) | The server that runs inside Claude Code: token, dashboard, voice, endpoints, permissions |
| [Gateway server](gateway-server.md) | The standalone alternative that calls the Claude API with your API key |
| [Hosting](hosting.md) | Run Claude and the channel on an always-on box, reachable over HTTPS from anywhere |
| [Troubleshooting](troubleshooting.md) | What the banners and errors mean, and how to fix the usual problems |
| [Architecture](architecture.md) | How the pieces fit together |

Deeper engineering notes for the Android app live next to its code:
[android/docs/ARCHITECTURE.md](../android/docs/ARCHITECTURE.md),
[android/docs/PROTOCOL.md](../android/docs/PROTOCOL.md) (the wire protocol both apps speak) and
[android/docs/PARITY.md](../android/docs/PARITY.md) (every behavior the two apps share).
