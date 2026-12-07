# Getting started

By the end of this guide your phone will be connected to a Claude Code session on your computer.
Point the camera at something, ask a question out loud, and Claude answers in a voice, with your
MCP tools and skills available.

```
 Phone / Meta glasses ──► channel server (Bun, port 18790) ──► Claude Code
   camera + voice          runs inside Claude Code              your tools and skills
```

There is a second way to run the server, the [Gateway](gateway-server.md), which calls the Claude
API with an API key instead of going through Claude Code. Most people want the channel server, and
this guide sets it up.

## 1. What you need

**On the computer** (macOS or Linux):

| Tool | Why | Install |
| --- | --- | --- |
| [Claude Code](https://claude.com/claude-code) | Claude itself; the channel server runs inside it | `npm install -g @anthropic-ai/claude-code`, then `claude` once to sign in |
| [Bun](https://bun.sh) 1.1+ | Runs the channel server | `curl -fsSL https://bun.sh/install \| bash` |
| Git | To clone the repository | your package manager |

**For the phone app**, build it yourself (there is no store release):

- **Android 10 or later:** JDK 21 and the Android SDK (Android Studio installs both). See
  [Android](android.md).
- **iPhone, iOS 17 or later:** a Mac with Xcode 26 and [XcodeGen](https://github.com/yonaskolb/XcodeGen).
  See [iOS](ios.md).

**Optional:** Meta glasses (Ray-Ban Meta or Oakley Meta) with the Meta AI app (see
[Meta glasses](glasses.md)), and an [ElevenLabs](https://elevenlabs.io) API key for natural voices.

The phone and the computer must be on the same Wi-Fi, unless you host the server somewhere
reachable (see [Hosting](hosting.md)).

## 2. Clone and run the installer

```bash
git clone <your clone URL> noxivision
cd noxivision
./setup.sh
```

`setup.sh` checks the tools above, installs the channel server's dependencies, writes the
`noxivision` entry of `.mcp.json` with the right absolute path, and can also build the Gateway
and the apps. You can do the same by hand:

```bash
cd channel && bun install && cd ..
cp .mcp.json.example .mcp.json
# edit .mcp.json: replace /absolute/path/to/noxivision with the path of your clone
```

`.mcp.json` is git-ignored because it holds a path on your machine.

## 3. Start Claude Code with the channel

From the repository root (where `.mcp.json` is):

```bash
claude --dangerously-load-development-channels "server:noxivision"
```

Claude Code starts the channel server as its `noxivision` MCP server. The server listens on port
**18790** on every network interface, and passes each message from the phone to this Claude
session. Claude answers through the server's `reply` tool.

The flag is needed because channels are a development feature of Claude Code. Keep this terminal
open: when Claude Code exits, the server stops, and the phone shows that it is reconnecting.

To stop Claude asking for approval each time it replies to the phone, see
[Channel server → Permissions](channel-server.md#permissions).

## 4. Get the address and the token

Open the dashboard on the computer: **http://localhost:18790**

It shows the **channel token** (a shared secret the phone must present), the computer's **IP
address**, and copy buttons for both. The token is created on the first run and stored in
`~/.claude/channels/noxivision/.channel-token`. The dashboard only shows it to a browser on the
computer itself.

## 5. Build and install the app

- Android: `cd android && ./gradlew installDebug` with the phone connected over USB
  ([details](android.md)).
- iPhone: `cd ios && xcodegen generate`, open `NoxiVision.xcodeproj`, choose your team, run
  ([details](ios.md)).

## 6. Connect

In the app, open **Settings → Server** and enter:

| Field | Value |
| --- | --- |
| Address | the computer's IP from the dashboard, such as `192.168.1.20` |
| Port | `18790` |
| HTTPS | off (on only for an `https://` address, such as a tunnel) |
| Token | the channel token from the dashboard |
| Server type | Auto |

Tap **Test connection**. It should say the channel server was reached and the token accepted.
Then go back and tap **Connect**. The app asks for each permission the first time it needs it,
with a screen explaining why.

## 7. Talk to Claude

Point the camera at something and tap the round button: "What am I looking at?" Stop speaking and,
after a short pause, your words go to Claude with the latest camera frame. The reply is read aloud,
and the microphone opens again so you can keep talking.

- **Hold** the button to talk for as long as you like; your words go when you let go.
- Tap **Type** to write instead of speaking.
- Swipe the mode wheel to tell Claude what kind of help you want (Mechanic, Documents, QR
  Scanner, …), or make your own modes.
- With the glasses, say **"Hey Meta, start Noxi Vision"** to start talking hands-free (Android;
  the app needs voice invocations set up, see [Meta glasses](glasses.md#hey-meta-start-noxi-vision)).

[Using the app](using-the-app.md) explains everything on the screen and in Settings.

## Next steps

- Add natural voices: paste an ElevenLabs key in the app (Settings → Voice) or on the dashboard.
- Use Meta glasses as the camera and microphone: [Meta glasses](glasses.md).
- Reach Claude from anywhere, not only on your Wi-Fi: [Hosting](hosting.md).
- Something doesn't work: [Troubleshooting](troubleshooting.md).
