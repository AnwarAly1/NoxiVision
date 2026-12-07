# Channel server

`channel/server.ts` connects the phone to a running Claude Code session. Claude Code starts it as
an MCP server (a *channel*), so each message from the phone arrives in that session, with your MCP
tools, skills and project context, and Claude answers through the server's `reply` tool.

It is a single Bun file with one dependency (`@modelcontextprotocol/sdk`).

## Run it

**With Claude Code** (the normal way). Add it to `.mcp.json` in the folder you start Claude Code
from (copy `.mcp.json.example` at the repository root):

```json
{
  "mcpServers": {
    "noxivision": {
      "command": "bun",
      "args": ["run", "/absolute/path/to/noxivision/channel/server.ts"]
    }
  }
}
```

Then start Claude Code with the channel loaded:

```bash
claude --dangerously-load-development-channels "server:noxivision"
```

The channel can also be installed as a Claude Code plugin: `channel/.claude-plugin/plugin.json`
declares it, with a `configure` skill that walks you through the settings.

**On its own**, only to test a connection (nobody reads the messages):

```bash
cd channel && bun install && bun server.ts
```

Only one server can use port 18790 at a time: stop this one before starting Claude Code.

## Settings

| Environment variable | Default | What it does |
| --- | --- | --- |
| `NOXIVISION_PORT` | `18790` | The port it listens on, on every interface |
| `NOXIVISION_TOKEN` | a random token, saved | The channel token phones must present |
| `ELEVENLABS_API_KEY` | none | Makes the server read replies with ElevenLabs and send the audio to the phone |
| `ELEVENLABS_VOICE_ID` | Charlotte | The ElevenLabs voice for server audio |
| `NOXIVISION_NO_BROWSER` | unset | Set it to skip opening the dashboard in a browser at startup |

The server keeps its state in `~/.claude/channels/noxivision/`:

| Path | What |
| --- | --- |
| `.channel-token` | The channel token (created on first run, owner-only permissions) |
| `.env` | Settings saved from the dashboard (the ElevenLabs key). Read at startup |
| `inbox/` | Pictures from the phone; Claude reads them from here |
| `outbox/` | Files for the phone, such as reply audio |

## The dashboard

Open **http://localhost:18790** on the computer. It shows:

- whether the server runs, how many phones are connected, and whether server voice is on,
- the channel token, with a copy button. It is only served to a browser on this computer,
- the computer's IP address and the settings to type in the phone, with copy buttons,
- a field to save an ElevenLabs key,
- on a Mac, a form to send the setup to an iPhone by iMessage.

## Security

- Every endpoint except `/health` and the dashboard page needs the channel token, as
  `Authorization: Bearer <token>`.
- `/token` answers only to a request made on the computer itself, naming `localhost`.
- Anyone with the token can talk to your Claude session, and Claude can use your tools. Keep the
  token private; to change it, delete `.channel-token` and restart Claude Code.
- The server listens on your LAN in plain HTTP. To reach it from outside, put it behind HTTPS (see
  [Hosting](hosting.md)) rather than opening the port to the internet.

## Permissions

By default Claude Code asks before each action the phone triggers, including each reply. Choose
what to allow:

**Replies only** (safest). In `.claude/settings.local.json`:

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

**All Noxi Vision tools** for this run:

```bash
claude --dangerously-load-development-channels "server:noxivision" \
  --allowedTools "mcp__noxivision__*"
```

**Everything, with no prompts** (only if you trust everyone who has the token):

```bash
claude --dangerously-load-development-channels "server:noxivision" \
  --permission-mode bypassPermissions
```

## Tools Claude gets

| Tool | What it does |
| --- | --- |
| `reply` | Sends a reply to the phone (`text`, optional `reply_to` and `files`). With an ElevenLabs key on the server, audio is made and sent with it |
| `edit_message` | Changes a reply already sent |

## Endpoints

The full wire protocol is in [android/docs/PROTOCOL.md](../android/docs/PROTOCOL.md).

| Endpoint | Auth | What |
| --- | --- | --- |
| `GET /` | none | The dashboard |
| `GET /health` | none | `{"status":"ok","mode":"channel","clients":n,"tts":bool,"auth":"required"}` |
| `GET /ws` | token | The phone's WebSocket: messages in, replies, edits and "thinking" out |
| `POST /upload` | token | A picture over 100 KB with its message (multipart) |
| `POST /message` | token | A text message without a WebSocket |
| `GET /activity` | token | Recent activity, for the dashboard |
| `GET /files/<name>` | none (unguessable names) | Reply audio and other files from `outbox/` |
| `GET /token` | this computer only | The channel token, for the dashboard |
| `GET /local-ip` | none | The computer's LAN addresses, for the dashboard |
| `POST /config/tts` | token | Saves an ElevenLabs key |
| `POST /send-sms` | token | macOS only: sends the setup by iMessage |
