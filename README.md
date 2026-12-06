<p align="center">
<img src="ClaudeVision/brand/noxi-icon.svg" alt="Noxi Vision" width="128" />
</p>

<h1 align="center">Noxi Vision</h1>

<p align="center">
<b>Let Claude see the world through your eyes</b><br>
<sub>Based on <a href="https://github.com/mrdulasolutions/visionclaude">VisionClaude</a> by MR Dula Solutions</sub>
</p>

<p align="center">
<img src="https://img.shields.io/badge/Channel_Mode-Claude_Code_Direct-37393F?style=flat-square&logo=anthropic&logoColor=white" />
<img src="https://img.shields.io/badge/Android-native_Kotlin-37393F?style=flat-square&logo=android&logoColor=white" />
<img src="https://img.shields.io/badge/iPhone-1080p_@_30fps-37393F?style=flat-square&logo=apple&logoColor=white" />
<img src="https://img.shields.io/badge/Meta_glasses-720p_@_30fps-37393F?style=flat-square" />
<img src="https://img.shields.io/badge/TTS-ElevenLabs_Flash-37393F?style=flat-square" />
</p>

---

**Noxi Vision** turns your Android phone, iPhone or Meta glasses into Claude's eyes and ears. Your phone connects directly to your Claude Code session — speak naturally, and Claude sees what you see, responds with voice, and uses ALL your MCP tools and skills.

```
Phone/Glasses   ──→  Channel Plugin  ──→  Claude Code (Opus)
  (camera+voice)     (WebSocket)          ALL your MCP tools
                                          ALL your skills
                                          Full Cowork session
```

> The Android app is native Kotlin: see [ClaudeVision/android](ClaudeVision/android/README.md). The iOS app is upstream VisionClaude's and keeps that name.

## Quick Start (5 minutes)

### What You Need

| Requirement | How to Get It |
|---|---|
| macOS 13+ | You probably have this |
| Node.js 18+ | `brew install node` |
| Bun | `curl -fsSL https://bun.sh/install \| bash` |
| Xcode 15+ | Mac App Store |
| iPhone (iOS 17+) | Physical device, USB cable |
| Claude Code CLI | `npm install -g @anthropic-ai/claude-code` |

### Step 1: Clone and Setup

```bash
git clone https://github.com/mrdulasolutions/visionclaude.git
cd visionclaude/ClaudeVision
./setup.sh
```

The interactive installer handles dependencies, API keys, and Xcode project generation:

<p align="center">
<img src="ClaudeVision/docs/images/setup-screenshot.png" alt="Noxi Vision setup" width="500" />
</p>

### Step 2: Start the Channel

Add the Noxi Vision channel as an MCP server in your project's `.mcp.json`:

```json
{
  "mcpServers": {
    "noxivision": {
      "command": "bun",
      "args": ["run", "/path/to/visionclaude/ClaudeVision/channel/server.ts"]
    }
  }
}
```

Then launch Claude Code with the channel enabled:

```bash
claude --dangerously-load-development-channels "server:noxivision"
```

### Step 3: Get Your Token

Open the dashboard in your browser:

```
http://localhost:18790
```

You'll see your **Channel Token**, your **computer's IP address**, and copy buttons for both. The dashboard also lets you set up ElevenLabs TTS, see connected phones and, on a Mac, send the setup to an iPhone via iMessage.

### Step 4: Connect Your Phone

Open Noxi Vision on your Android phone (or the VisionClaude app on your iPhone), go to **Settings**, and enter:

| Setting | Value |
|---|---|
| **Host** | Your computer's IP (shown on dashboard) |
| **Port** | `18790` |
| **Channel Token** | Copy from dashboard |

Tap **Connect**. You should see a green status indicator — you're now talking directly to your Claude Code session.

### Step 5: Start Talking

Point your camera at something and say *"What am I looking at?"* — Claude describes it. Say *"Email this to my team"* — Claude uses your email MCP tool. Every tool and skill in your Cowork session is available through voice.

---

## Features

### Vision
- **iPhone camera** — 1920x1080 (1080p) @ 30fps, continuous autofocus
- **Meta Ray-Ban glasses** — 1280x720 (720p) @ 30fps via DAT SDK
- High-performance `CADisplayLink` renderer (smooth video, not snapshots)
- 85% JPEG quality for accurate text/brand/object identification

### Voice
- **STT**: Apple Speech Recognition (on-device, privacy-first)
- **TTS**: ElevenLabs Flash v2.5 with 10 selectable voices, or Apple TTS fallback
- Tap-to-interrupt: stop Claude mid-sentence
- Bluetooth mic routing for hands-free glasses operation
- Configurable from the web dashboard or iOS app settings

### Channel Dashboard (http://localhost:18790)

<p align="center">
<img src="ClaudeVision/docs/images/dashboard-screenshot.png" alt="Noxi Vision dashboard" width="500" />
</p>

- Graphite look, the same as the Android app's, with live status
- Auto-detects and displays your computer's IP
- One-click copy for token, IP, and all settings
- Configure ElevenLabs API key directly
- Live count of connected phones
- On a Mac: send the setup to an iPhone via iMessage

### Security
- **Shared secret token** — auto-generated, required for all connections
- Token stored at `~/.claude/channels/noxivision/.channel-token` (owner-only permissions); an install from before the rename keeps using `~/.claude/channels/visionclaude/`, so its token stays valid
- Health endpoint is public; everything else requires auth
- Override with `NOXIVISION_TOKEN=your-custom-token` env var (`VISIONCLAUDE_TOKEN` still works)

### Auto-Approve Permissions

By default, Claude Code prompts for approval on every action from the phone. Choose your comfort level:

**Replies only** (safest) — add to `.claude/settings.local.json`:
```json
{
  "permissions": {
    "allow": [
      "mcp__noxivision__reply",
      "mcp__noxivision__edit_message",
      "Read(~/.claude/channels/noxivision/**)"
    ]
  }
}
```

**All Noxi Vision tools** (convenient):
```bash
claude --dangerously-load-development-channels "server:noxivision" \
  --allowedTools "mcp__noxivision__*"
```

**Full hands-free** (use with care — skips ALL prompts):
```bash
claude --dangerously-load-development-channels "server:noxivision" \
  --permission-mode bypassPermissions
```

---

## Gateway Mode (Alternative)

If you don't use Claude Code, the standalone gateway server works with just an Anthropic API key:

```bash
cd ClaudeVision/server
cp .env.example .env        # Add your ANTHROPIC_API_KEY
npm install && npm run build && npm start
```

Gateway Mode auto-discovers MCP servers from your Claude Desktop config and skills from your local repos. It uses the Claude API directly instead of going through Claude Code.

### Adding MCP Servers (Gateway Mode)

Edit `~/Library/Application Support/Claude/claude_desktop_config.json`:

**Local server:**
```json
{
  "mcpServers": {
    "slack": {
      "command": "npx",
      "args": ["-y", "@anthropic/mcp-slack"],
      "env": { "SLACK_BOT_TOKEN": "xoxb-your-token" }
    }
  }
}
```

**Remote server:**
```json
{
  "mcpServers": {
    "paysponge": {
      "url": "https://api.wallet.paysponge.com/mcp",
      "headers": { "Authorization": "Bearer your-api-key" }
    }
  }
}
```

Restart the gateway after changes: `lsof -ti:18790 | xargs kill -9 && npm start`

---

## Meta Ray-Ban Glasses

1. Install **Meta AI** app → pair glasses via Bluetooth
2. **Developer Mode**: Meta AI → Settings → your glasses → Developer Mode → ON
3. Restart glasses (hold button 15s to power off, press to power on)
4. Register at [developers.meta.com](https://developers.meta.com): Create app → Wearables → iOS config (Team ID + Bundle ID `com.claudevision.app`) → create version → assign to release channel
5. In the app (Noxi Vision on Android, VisionClaude on iOS): Settings → **Connect Glasses via Meta AI** → Approve. On Android, Developer Mode in Meta AI is enough: see [the Android README](ClaudeVision/android/README.md)
6. Switch camera source to **Meta Ray-Ban**

The DAT SDK is included via SPM from [facebook/meta-wearables-dat-ios](https://github.com/facebook/meta-wearables-dat-ios).

By using the Wearables Device Access Toolkit, you agree to the [Meta Wearables Developer Terms](https://wearables.developer.meta.com/terms) and [Acceptable Use Policy](https://wearables.developer.meta.com/acceptable-use-policy).

---

## ElevenLabs Voices

Configure via the web dashboard (http://localhost:18790) or iOS app Settings.

| Voice | Style | Gender |
|---|---|---|
| Rachel | Calm & warm | Female |
| Drew | Well-rounded | Male |
| Clyde | Deep & strong | Male |
| Paul | Ground news | Male |
| Domi | Assertive | Female |
| Dave | British conversational | Male |
| Fin | Irish | Male |
| Sarah | Soft & young | Female |
| Antoni | Well-rounded | Male |
| Elli | Young & emotional | Female |

Uses `eleven_flash_v2_5` model for lowest latency.

---

## Architecture

```
ClaudeVision/
├── channel/                    # Channel Mode (recommended)
│   ├── server.ts               # MCP channel + WebSocket + dashboard
│   ├── status.html             # Web dashboard (Graphite)
│   └── package.json
├── server/                     # Gateway Mode (standalone alternative)
│   ├── src/
│   │   ├── index.ts            # Express + branded ASCII console
│   │   ├── claude-client.ts    # Claude API + vision + tool loop
│   │   ├── mcp-manager.ts      # MCP server lifecycle (stdio + remote)
│   │   ├── skill-loader.ts     # SKILL.md auto-discovery
│   │   └── routes/             # REST endpoints
│   └── skills/                 # Built-in skills
├── android/                    # Noxi Vision for Android (Kotlin/Compose)
├── brand/                      # Logos: the noxi SVGs (trace.py), the Noxi Vision logo (noxivision.py)
├── ios/                        # iOS app, upstream VisionClaude (Swift/SwiftUI)
│   ├── Models/                 # Config, API types
│   ├── Services/               # Camera, speech, Ray-Ban, bridge
│   ├── ViewModels/             # Session orchestrator
│   └── Views/                  # UI (Apple HIG design)
├── setup.sh                    # Interactive installer
├── LICENSE                     # MIT
├── CONTRIBUTING.md
└── CODE_OF_CONDUCT.md
```

---

## License

MIT, as upstream VisionClaude (© 2026 MR Dula Solutions): see [LICENSE](LICENSE).

## Disclaimer

This project is not affiliated with, endorsed by, or officially connected to Anthropic, PBC, Meta Platforms, Inc., or ElevenLabs, Inc. Claude is a trademark of Anthropic. Meta, Ray-Ban, and the Meta Wearables Device Access Toolkit are trademarks of Meta Platforms, Inc. ElevenLabs is a trademark of ElevenLabs, Inc.

---

<p align="center">
Noxi Vision · based on <a href="https://github.com/mrdulasolutions/visionclaude">VisionClaude</a> by <a href="https://github.com/mrdulasolutions">MR Dula Solutions</a>
</p>
