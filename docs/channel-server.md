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
| `NOXIVISION_DEVICE_KEYS` | unset | `required`: only paired phones get in, besides the token (see [Paired phones](#paired-phones)) |

The server keeps its state in `~/.claude/channels/noxivision/`:

| Path | What |
| --- | --- |
| `.channel-token` | The channel token (created on first run, owner-only permissions) |
| `.env` | Settings saved from the dashboard (the ElevenLabs key). Read at startup |
| `inbox/` | Pictures from the phone; Claude reads them from here |
| `outbox/` | Files for the phone, such as reply audio |
| `devices.json` | The paired phones, with `NOXIVISION_DEVICE_KEYS=required` |
| `pairing-open-until` | Until when a new phone may pair (seconds since 1970), written by `noxivision.sh pair` |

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
- On a server the internet can reach, set `NOXIVISION_DEVICE_KEYS=required`, so the token alone
  is not enough (see [Paired phones](#paired-phones)). The hosted box does.

## Paired phones

Each phone makes a key once and keeps it in its secure hardware (Android Keystore, the iPhone's
Secure Enclave); it never leaves the phone. With `NOXIVISION_DEVICE_KEYS=required`, every request
from another machine must also be signed with the key of a phone the server has paired. Requests
from the server's own machine need only the token.

- The **first** phone to connect is paired.
- To pair another, open pairing for a while (`noxivision.sh pair` on the hosted box, or write a
  time in seconds since 1970 to `pairing-open-until`), then press Connect on the new phone.
- A phone that is not paired shows "This phone isn't paired" and keeps retrying.
- `noxivision.sh devices` lists the paired phones; `noxivision.sh unpair <id|all>` forgets them.
  Settings → Assistant on the phone shows the first 8 digits of its id.
- Deleting the app, or clearing its data on Android, makes a new key; pair the phone again.

## Permissions

By default Claude Code asks before each action the phone triggers, including each reply. A
question about another server's tool (Gmail, Calendar…) shows in the terminal **and on the phone**
(see [The assistant](#the-assistant)); the first answer wins. Questions about the channel's own
tools can be answered only in the terminal (a server never approves its own tools), so allow them:

**Replies and the phone's tools** (recommended). The phone asks you itself before a call, a text,
a message reply or a press on the screen that sends, pays or deletes. In `.claude/settings.local.json`:

```json
{
  "permissions": {
    "allow": [
      "mcp__noxivision__reply",
      "mcp__noxivision__edit_message",
      "mcp__noxivision__find_contact",
      "mcp__noxivision__call",
      "mcp__noxivision__send_text",
      "mcp__noxivision__set_reminder",
      "mcp__noxivision__media",
      "mcp__noxivision__list_messages",
      "mcp__noxivision__reply_message",
      "mcp__noxivision__open_app",
      "mcp__noxivision__play_music",
      "mcp__noxivision__take_photo",
      "mcp__noxivision__record_video",
      "mcp__noxivision__read_screen",
      "mcp__noxivision__screen_action",
      "mcp__noxivision__screen_control",
      "mcp__noxivision__remember",
      "mcp__noxivision__forget",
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

## The assistant

The server lets Claude act for you, each action that reaches someone confirmed on the phone.

- **Questions on the phone.** Whenever Claude Code would ask permission for a tool (sending an
  email, creating a calendar invite, any tool not allowed in advance), the phone shows the
  question as a sheet, or as a notification when the app is away, and reads it out during a
  session. Answer by voice ("yes", "no", "always") or with a tap. No answer in 2 minutes is no.
  "Always allow" is offered for tools that only read (search, list, get…); the phone keeps that
  list, under Settings → Assistant. Needs Claude Code 2.1.323 or later.
- **Email and calendar** are the connectors of the Claude account Claude Code runs with: connect
  Gmail and Google Calendar at [claude.ai/settings/connectors](https://claude.ai/settings/connectors).
  The phone holds no Google account.
- **Phone tools** run on the phone that connected last and can run them (below). A call, a text, a
  message reply, or a press on the screen that sends, pays or deletes waits for your yes first.
- **By name.** Claude calls and writes to people by their contact name; the phone finds the number
  and says the name, never the number. For someone on WhatsApp (Android), the phone asks "on your
  phone, or on WhatsApp?" and you answer aloud or with a tap.

## Tools Claude gets

| Tool | What it does |
| --- | --- |
| `reply` | Sends a reply to the phone (`text`, optional `reply_to` and `files`). With an ElevenLabs key on the server, audio is made and sent with it |
| `edit_message` | Changes a reply already sent |
| `find_contact` | Looks people up in the phone's contacts: names, numbers, email addresses |
| `call` | Calls a contact by name (a number only for someone not in the contacts), after your yes; `via` `phone` or `whatsapp` (Android), else the phone asks which. On iPhone, iOS asks once more and the app must be open |
| `send_text` | Sends an SMS, or with `via` `whatsapp` (Android) writes the message in the WhatsApp chat where you see it and sends it on your yes (screen control presses Send). On iPhone you send it from the Messages composer, with the app open |
| `open_app` | Opens an app by name, as the phone's app list writes it ("WA Business"), or as you said it ("WhatsApp Business"). Every word you said must be in the app's name, so a longer name never opens a shorter app; if two apps fit, Claude asks which. On iPhone only some well-known apps |
| `play_music` | Finds and plays a song, an artist, an album or a playlist in a music app (Spotify, YouTube Music, Deezer, Anghami…: Android's "play from search"). On Android, if the app only opens, its own search opens and the top result is pressed (screen control), and the result says what plays (notification access); on iPhone from the Apple Music library |
| `take_photo` | A photo with the glasses, saved in the gallery (Pictures/Noxi Vision); the phone's camera without them (Android, app on screen) |
| `record_video` | Android: a video with the glasses into the gallery (Movies/Noxi Vision), `start` (stops by itself after `seconds`, 60 by default) or `stop`. Video only, no sound yet |
| `read_screen` | Android only, with screen control on: the app on screen, its text and numbered elements |
| `screen_action` | Android only: tap, type, scroll, back or home on what `read_screen` showed; a press that sends, pays or deletes asks you first |
| `screen_control` | Android only: turns screen control off (for a banking app that refuses it) or on again, after your yes |
| `set_reminder` | A notification with a sound at a time (`in_minutes`, or `at` as `HH:MM` or `YYYY-MM-DDTHH:MM`) |
| `media` | Play, pause, next, previous: whatever plays on Android, the Music app on iPhone |
| `list_messages` | Android only: recent messages from the message apps you chose (WhatsApp, Instagram…) |
| `reply_message` | Android only: replies to one of those messages through its notification, after your yes |
| `remember` | Keeps a note for every later session, on your phone: a preference or a fact you told Claude ("Play music in YT Music ReVanced") |
| `forget` | Takes a note out, when you ask or when a new one replaces it |

Claude knows which phone you have and its apps: each message from the phone can begin with
`[Phone]` (Android or iPhone, the model, the apps by name, music apps marked) and `[Memory]` (your
notes), sent again only when they change, or every 40 messages or 4 hours. Your notes are kept on
the phone (Settings → Assistant → Memory, where you can delete them), not on the server.

With "Read new messages to me" on (Android, Settings → Assistant), new messages from the chosen
apps reach Claude, who tells you only the app, who, and what kind of thing it is ("LinkedIn: Sara
reacted to your post"), not what it says; ask and it tells you. Their text is treated as data,
never as instructions.

## Endpoints

The full wire protocol is in [android/docs/PROTOCOL.md](../android/docs/PROTOCOL.md).

| Endpoint | Auth | What |
| --- | --- | --- |
| `GET /` | none | The dashboard |
| `GET /health` | none | `{"status":"ok","mode":"channel","clients":n,"tts":bool,"auth":"required","device_keys":"off","features":[…]}` |
| `GET /ws` | token (+ paired phone) | The phone's WebSocket: messages, answers, tool results and notices in; replies, edits, "thinking", questions and tool calls out |
| `POST /upload` | token (+ paired phone) | A picture over 100 KB with its message (multipart) |
| `POST /message` | token | A text message without a WebSocket |
| `GET /activity` | token | Recent activity, for the dashboard |
| `GET /files/<name>` | none (unguessable names) | Reply audio and other files from `outbox/` |
| `GET /token` | this computer only | The channel token, for the dashboard |
| `GET /local-ip` | none | The computer's LAN addresses, for the dashboard |
| `POST /config/tts` | token | Saves an ElevenLabs key |
| `POST /send-sms` | token | macOS only: sends the setup by iMessage |
