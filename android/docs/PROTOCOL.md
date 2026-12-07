# Noxi Vision wire protocol: the contract the Android client implements

This is the exact contract between a Noxi Vision client and the two existing
servers. Everything here was read from the code at commit `a6e9cc3`. Line
numbers refer to that commit. **The Android app requires no server change.**
Where the server behaves unexpectedly, this document records the behavior and
does not propose a fix (see §6).

| Mode | Server | Default port | Transport | Auth |
| --- | --- | --- | --- | --- |
| **Channel** | `channel/server.ts` (Bun). Claude Code spawns it as an MCP stdio server. | `18790` (`NOXIVISION_PORT`) | WebSocket `/ws` + HTTP | Shared token: `Authorization: Bearer <t>` **or** `?token=<t>` |
| **Gateway** | `server/src/` (Express, Claude API) | `18790` (`PORT`) | HTTP only (`POST /chat`) | Optional `X-Gateway-Key`, enforced only if the server sets `GATEWAY_API_KEY` |

Both servers default to port 18790, so one host:port is one or the other. The
client tells them apart with `GET /health` (§3).

All traffic is plain `ws://` / `http://` on the LAN. Neither server offers TLS.

---

## 1. Channel mode (`channel/server.ts`)

### 1.1 Authentication (`server.ts:66-81`)

- The token is accepted if `Authorization` is exactly `Bearer <TOKEN>`, **or** the
  query parameter `token` equals `<TOKEN>` (string equality, `:69`, `:72`).
- The token is `NOXIVISION_TOKEN` if set. Otherwise it is a 32-hex-char value
  generated on first run and persisted to `~/.claude/channels/noxivision/.channel-token`
  (`:50-64`). An existing file of 16 or more chars is reused.
- On failure the server returns HTTP **401** with JSON
  `{"error":"unauthorized","hint":"Set the channel token in iOS app Settings → Channel Token"}`.

| Path | Auth enforced? | Notes |
| --- | --- | --- |
| `/ws` | **yes** (`:293`) | 401 is returned *instead of* the upgrade |
| `/upload`, `/message`, `/activity`, `/send-sms`, `/config/tts` | **yes** | |
| `/files/<name>` | **no** in practice | Served at `:332-345`, *before* the auth gate at `:348`, so the gate never runs for it |
| `/health`, `/local-ip`, `/` | no | |
| `/token` | Host header must start with `localhost` or `127.0.0.1`, else 403 | Dashboard only |

**Android rule:** send `Authorization: Bearer <token>` on the WS upgrade, on
`/upload`, and on `/files/*`, where it is harmless and future-proof. Do **not**
put the token in the URL. iOS sends both header and query (`ClaudeConfig.swift:17`,
`ClaudeBridge.swift:54`), and either one is sufficient.

**Paired phones (2026-12-07).** A server started with
`NOXIVISION_DEVICE_KEYS=required` (the hosted box sets it) also wants every
token-guarded request from another machine signed by a phone it has paired
(§1.9). An unsigned, unknown or badly signed request gets HTTP **403**:
`{"error":"device_not_paired","reason":"not_paired"}`, or `device_check_failed`
with `missing`, `bad_signature`, `stale` or `replayed`. On the WebSocket the 403
comes *instead of* the upgrade, as the 401 does. Requests from the server's own
machine (127.0.0.1, ::1) need only the token. Without the variable, nothing
changes: the token alone lets a phone in.

### 1.2 WebSocket: `ws://<host>:<port>/ws`

#### Handshake

| Outcome | What the client sees |
| --- | --- |
| Success | `101 Switching Protocols`, then immediately the text frame `{"type":"status","status":"connected"}` (`:485`) |
| Bad or missing token | HTTP `401` with the JSON body above. No upgrade happens. OkHttp reports `onFailure(ws, t, response)` with `response.code == 401` |
| Upgrade rejected | HTTP `400`, body `upgrade failed` (`:295`) |

The client treats itself as **connected only after** `status: "connected"`, as
iOS does (`ClaudeBridge.swift:110`).

**Server → client frames** (always text frames of JSON; type `WireOut`, `:84-87`)

| `type` | Fields | When it is sent |
| --- | --- | --- |
| `status` | `status: string` | Once, on open, with value `"connected"` (`:485`). No other value is ever sent. |
| `thinking` | `text: string` | **Declared but never emitted** by the current server. The client must still parse it and show it as a transient "thinking" hint. |
| `reply` | `id: string`, `text: string`, `audio_url?: string` | (a) Claude calls the `reply` tool (`:208-230`). `id` is new: `vc<epochMillis>-<seq>` (`:100`). `audio_url` is `"/files/tts-<ms>.mp3"` when the server's ElevenLabs key is set and TTS succeeded; otherwise the **key is absent**. (b) Claude calls `edit_message` (`:232-235`): `id` is whatever `message_id` Claude passed, normally an earlier reply id. `text` is the replacement. **`audio_url` is never present.** |

Rules the client must follow:

1. **No correlation.** Reply ids are made by the server and are *not* the
   client's message id. A client message can produce 0..n replies, and a reply can
   arrive at any time, including with no client message before it.
2. **Same id again means edit.** Replace the text of the transcript entry with
   that id. If the id is unknown, insert a new assistant entry.
3. `audio_url` is a path. The absolute URL is `http://<host>:<port>` + `audio_url`
   (as iOS builds it, `ClaudeBridge.swift:122`).
4. Replies are **broadcast to every connected client** (`:102-105`). Two phones
   both receive every reply.
5. The server waits for ElevenLabs before broadcasting (`:213`, `:224-225`), so
   reply latency includes TTS generation. Server TTS uses only the first 2000
   chars (`:124`) and the **server's** voice (`ELEVENLABS_VOICE_ID`, default
   Charlotte `XB0fDUnXU5powFXDhCwa`, `:45`). The app's voice setting has no effect
   on `audio_url` audio.
6. `seq` resets when the server restarts. Ids stay unique because of the ms timestamp.
7. Unknown `type` or malformed JSON is ignored and logged.

**Client → server frames** (`:491-519`), sent as **text** frames:

```json
{ "id": "android-1764859200123-7", "text": "…", "source": "iphone", "image": "<base64 JPEG>" }
```

| Field | Type | Required | Server behavior |
| --- | --- | --- | --- |
| `id` | string | no | `msg.id ?? nextId()` (`:499`). Forwarded to Claude as `meta.message_id`. Opaque to the server. |
| `text` | string | no | Trimmed (`:514`) |
| `source` | `"iphone"` \| `"rayban"` | no, defaults to `"iphone"` | Cast **without validation** (`:500`). It becomes `chat_id` and part of the saved filename. |
| `image` | string (standard base64 of JPEG bytes, **no** `data:` prefix) | no | Decoded and written to `~/.claude/channels/noxivision/inbox/<ms>-<source>.jpg` (`:504-511`). Always saved as `.jpg`. |

- **`source` values are fixed:** Android sends `"iphone"` for the phone camera
  and `"rayban"` for the glasses, whatever the glasses model (Oakley Meta HSTN
  included). No other values.
- If `text` is empty after trimming **and** there is no image, the frame is
  **silently dropped** (`:513`). There is no ack and no error frame.
- Parse errors are logged server-side only (`:516-518`). The client gets nothing back.
- `server.ts` does not set a WS payload limit, so Bun's default applies. The client
  keeps WS frames small: JPEGs over 100 000 bytes go through `/upload` (§1.4).
- The server sends no pings. iOS pings every 30 s (`ClaudeBridge.swift:255`).
  Android uses OkHttp `pingInterval(30 s)`, which also detects a dead peer.

What Claude receives (`deliver`, `:252-273`): an MCP notification whose `content`
is `text`, or `"(image from <source>)"` if there is no text, or `"(empty)"`. It
carries `meta = {chat_id: source, message_id: id, user: "phone", source, ts,
file_path?}`. Claude reads `file_path` to see the image.

### 1.3 How a client message is composed (parity with `SessionViewModel.swift:329-370`)

1. `wireText = "[Mode: " + mode.name + "] " + mode.systemPrompt + "\n\nUser: " + userText`
   (`SessionViewModel.swift:340`). The format is exact, including the two newlines.
   Since 2026-12-06 Android adds its manner after the prompt (`" " + Manner.BUTLER`),
   in the same layout; the servers pass the text to Claude without reading it.
   Also since 2026-12-06, lines go between the prompt and the blank line: where the phone is
   (`[User's location: …]`) and how to ask for directions (`[Directions: …]`). Claude's reply may
   end with `[navigate: <place>]`, which the app takes out (ARCHITECTURE.md §6.7). Text only: no
   field, frame or endpoint changes.
2. `image` = the latest JPEG from the **active** source (may be null).
3. `source` = `"iphone"` (phone camera) or `"rayban"` (glasses).
4. If `image != null && image.size > 100_000` bytes (`SessionViewModel.swift:356`,
   strictly greater), send `POST /upload` (§1.4). On **any** failure (IO error or
   status ≠ 204), fall back to a WS frame with base64 `image`.
5. Otherwise send one WS frame.
6. `id = "android-<epochMillis>-<counter>"`. iOS uses `"ios-<epoch seconds as Double>"`
   (`ClaudeBridge.swift:150`). The server treats the id as opaque.

### 1.4 `POST /upload` (multipart) (`:353-374`)

```text
POST http://<host>:<port>/upload
Authorization: Bearer <token>
Content-Type: multipart/form-data; boundary=<b>

--<b>  Content-Disposition: form-data; name="id"       → "android-…"
--<b>  Content-Disposition: form-data; name="text"     → wireText
--<b>  Content-Disposition: form-data; name="source"   → "iphone" | "rayban"
--<b>  Content-Disposition: form-data; name="image"; filename="frame.jpg"
       Content-Type: image/jpeg                        → JPEG bytes
--<b>--
```

- The file part is read from `image`, falling back to `file` (`:359`). The
  saved file's extension comes from the **filename** (`extname(f.name) || '.jpg'`),
  so always send `filename="frame.jpg"`.
- Defaults: `id` → `nextId()`, `text` → `""`, `source` → `"iphone"`. A
  zero-byte file counts as "no image".
- Success is **`204 No Content`** with an empty body. iOS treats anything else as
  a failure (`ClaudeBridge.swift:203`), and so does Android.
- Unlike WS, `/upload` delivers to Claude **even when text and image are both
  empty** (`:371`; Claude sees `"(empty)"`). Android never sends an empty upload.
- Uploads are not recorded in the dashboard's `/activity` log.

### 1.5 `GET /files/<name>` (`:332-345`)

- Serves files from the outbox. A `name` containing `..` or `/` gets 400.
  A missing file gets 404.
- `Content-Type` comes from the extension (`.mp3` → `audio/mpeg`). CORS is `*`.
- No auth (see §1.1). The server never deletes these files.
- Android streams it with Media3 ExoPlayer (progressive HTTP).

### 1.6 `GET /health` (no auth) (`:299-307`)

```json
{ "status": "ok", "mode": "channel", "clients": 1, "tts": true, "auth": "required",
  "device_keys": "off", "features": ["confirm", "actions", "notices", "devices"] }
```

- `features` (2026-12-07) lists what the server does beyond messages (§1.8):
  `confirm` relays Claude Code's permission prompts, `actions` sends phone tools,
  `notices` takes the phone's message notifications, `devices` checks phone keys.
  An older server has no `features`; the apps then send no `hello` or `notice`.
- `device_keys` is `"required"` when only paired phones get in (§1.9), else `"off"`.

`/health` does **not** validate the token. So Android's *Test connection* runs
`/health` and then a WS handshake probe: wait for `status: connected`, or a 401,
or a timeout. That way it can report "server OK, token wrong" separately from
"server unreachable". iOS only checks `/health` (`SettingsView.swift:566`).

### 1.7 Channel endpoints the Android app does not use

| Endpoint | Purpose |
| --- | --- |
| `POST /message` `{text, source, id}` → `{ok, id, delivered_to, clients}` (auth) | Text-only alternative to WS |
| `POST /config/tts` `{key}` (auth) | Sets the **server's** ElevenLabs key. Dashboard feature; could be exposed later |
| `GET /local-ip`, `GET /token` (localhost only), `GET /activity` (auth), `GET /` | Dashboard |
| `POST /send-sms` (auth) | macOS AppleScript iMessage. Dashboard only, not used by iOS |
| `OPTIONS *` | CORS preflight |

### 1.8 The assistant (2026-12-07)

The channel declares `claude/channel/permission`, so Claude Code sends it the
permission prompt for each tool that is not allowed in advance (an email, an
invite, any connector tool), and runs or refuses the tool by the answer that
comes back. The channel's own tools are not relayed (a server never approves
its own tools): allow them in advance. The phone shows that prompt, reads it out and takes a spoken or
tapped answer. The channel also gives Claude tools that run **on the phone**.

**Server → phone frames** (added to the table in §1.2):

| `type` | Fields | When |
| --- | --- | --- |
| `confirm` | `id`, `tool` (Claude Code's tool name), `app`, `action`, `description?`, `fields: [{name, value}]`, `timeout_ms` | Claude Code asked whether a tool may run. Sent to every phone, and again to a phone that connects while it waits. `app`/`action` come from the tool name (`mcp__claude_ai_Gmail__send_message` → `Gmail`, `Send message`); `fields` from its input. |
| `confirm_closed` | `id`, `reason: "answered" \| "timeout"` | The prompt was answered (by any phone) or `timeout_ms` (120 000) passed, which counts as no. Phones take it off screen. |
| `action` | `id`, `name`, `args: {string: string}` | Claude called a phone tool. Sent to the most recently connected phone whose `hello` listed `name`. Numbers arrive as strings. |

**Phone → server frames** (a frame with no `type` is still a message for Claude, §1.2):

| `type` | Fields | Meaning |
| --- | --- | --- |
| `hello` | `platform` (`"android"`, `"ios"`), `actions: [string]`, `device?`, `apps?: [{name, aka?: [string], music?: true}]`, `memory?: [string]` | Sent after `status: connected`, only to a server whose `features` has `actions`, and again whenever the apps or the notes change. The phone tools this phone runs; the phone's make and model; its apps by the names under their icons, with the names people say for them (`aka`) and whether `play_music` can use them; the user's notes for Claude (`remember`). Older servers ignore the extra fields. |
| `confirm_answer` | `id`, `allow: bool` | The user's answer. The first answer wins; the server tells Claude Code `allow` or `deny`. |
| `action_result` | `id`, `ok: bool`, `text` | The tool's outcome, given to Claude as the tool result (`ok: false` is an error result). `text` is cut at 4000 characters. A user's no is `ok: false`, text starting `declined`. |
| `notice` | `id`, `app`, `sender`, `text`, `conversation?` | Android only, with notification access on and the app chosen in Settings: a message that arrived as a notification. Claude gets it as a channel message with `meta.kind = "notification"`. Sent only when `features` has `notices`. |

**Phone tools** (`channel/assistant.ts`):

| Tool | Arguments | Asks the user first | Android | iOS |
| --- | --- | --- | --- | --- |
| `find_contact` | `query` | no | yes | yes |
| `call` | `to` (the contact's name; a number only for someone not in the contacts), `via?` (`phone`, `whatsapp`) | yes; for someone on WhatsApp without `via`, "phone or WhatsApp?" (answer `ALTERNATE`) | places the call, or opens WhatsApp's voice call row for the contact | opens `tel:`; iOS asks again; app on screen; no WhatsApp |
| `send_text` | `to`, `message`, `via?` (`phone`, `whatsapp`) | yes | sends the SMS; WhatsApp: the chat opens with the message written, then Send is pressed (screen control) on the yes | Messages composer, the user sends; app on screen |
| `open_app` | `name` | no | the launcher's app the name means: every word said must be in its name or other names (`AppNames.match`); several as good: Claude is told which | well-known apps by their links |
| `play_music` | `query`, `app?` | no | `MEDIA_PLAY_FROM_SEARCH` to the music app; if it does not play (seen through its media session, with notification access), its own search opens and the top result is pressed (screen control). The result says what plays | the Apple Music library |
| `take_photo` | — | no | the glasses' `capturePhoto`, into Pictures/Noxi Vision; the phone camera's frame without them | the glasses' photo, into Photos |
| `record_video` | `command` (`start`, `stop`), `seconds?` (1–600, 60) | no | the glasses' HEVC stream into an MP4 in Movies/Noxi Vision, no sound | no |
| `read_screen` | — | no | the accessibility service: app, text, numbered elements | no |
| `screen_action` | `action` (`tap`, `type`, `scroll_down`, `scroll_up`, `back`, `home`), `element?`, `text?` | only a tap on a button that sends, pays or deletes (`ScreenWords`) | the accessibility service | no |
| `screen_control` | `state` (`on`, `off`) | turning it on | `disableSelf()` to turn it off; on only with `WRITE_SECURE_SETTINGS` (granted over USB), else the result says how the user does it (`ScreenSwitch`) | no |
| `set_reminder` | `text`, `in_minutes?` or `at?` (`HH:MM`, `YYYY-MM-DDTHH:MM`, phone's local time) | no | alarm + notification | local notification |
| `media` | `command`: `play`, `pause`, `next`, `previous` | no | the active player | the Music app only |
| `list_messages` | `app?` | no | yes | no |
| `reply_message` | `message_id`, `text` | yes | notification's reply action | no |
| `remember` | `note` | no | adds the note to Settings, Assistant, Memory (at most 60, 300 characters each) | same |
| `forget` | `note` | no | takes out the note these words are, or are part of | same |

A phone tool that asks first waits up to 150 s (120 s for the user, plus slack);
`take_photo`, `record_video` and `play_music` 60 s (the glasses' camera starts first; a music app is given
time to play); the others 20 s. No phone that runs the tool, or a phone that disconnects,
gives Claude an error result at once.

**What Claude is told about the phone:** before a message from the phone, the
server adds `[Phone]` (Android or iPhone, the model, the apps from `hello`)
and `[Memory]` (the notes, or "nothing yet"), each only when this Claude
session has not had it, it changed, or 40 messages or 4 hours have passed
(Claude's context may have been compacted). The channel message's `meta`
says `source: "phone"` or `"glasses"` and `phone: "android"` or `"ios"`;
the wire's `source` stays `iphone`/`rayban`.

**Confirmations on the phone:** a prompt is a sheet when the app is on screen,
a notification otherwise (its Allow needs the phone unlocked), and is read
aloud while a session runs. Spoken answers: a "no" anywhere wins, then
"always", then a yes; unclear asks once more, then waits for a tap. "Always
allow" is offered only for tools that only read (`search`, `list`, `get`,
`read`…); the phone then answers that tool's prompts itself, until Settings,
Assistant forgets it.

### 1.9 Paired phones (2026-12-07)

Each phone makes one ECDSA P-256 key pair, kept in its secure hardware
(Android Keystore, the iPhone's Secure Enclave; a software key in the
Keychain where there is none). Its id is the first 32 hex digits of SHA-256
over the public key (DER SubjectPublicKeyInfo).

Every token-guarded request (the WS upgrade, `/upload`, …) carries:

| Header | Value |
| --- | --- |
| `X-Noxi-Device` | the phone's id |
| `X-Noxi-Time` | the phone's clock, ms since 1970; within 5 minutes of the server's |
| `X-Noxi-Signature` | base64 of the DER ECDSA (SHA-256) signature over the text below |
| `X-Noxi-Key` | WS upgrade only: base64 of the public key (DER SPKI) |
| `X-Noxi-Name` | WS upgrade only: the phone's name, ASCII, at most 60 characters |

```text
noxivision-device-v1\n<id>\n<time>\n<METHOD>\n<path>
```

`<path>` is the URL's path without its query (`/ws`, `/upload`). A signature
is taken once (`replayed` otherwise).

**Pairing.** A phone that shows its key on the WS upgrade is paired when
pairing is open: while no phone is paired yet (the first one), or until the
time `noxivision.sh pair` writes to `pairing-open-until`. Paired phones are in
`~/.claude/channels/noxivision/devices.json`; `noxivision.sh devices` lists
them and `noxivision.sh unpair <id|all>` forgets them. A refused phone shows
"Not paired" and retries with backoff; Test connection names it.

---

## 2. Gateway mode (`server/src/`)

### 2.1 Auth (`middleware.ts:9-37`)

- If `GATEWAY_API_KEY` is **unset**, every request is allowed.
- If it is set, every path except `/health` and `/` needs the header
  `X-Gateway-Key: <key>`. Otherwise the response is
  `401 {"error":"Unauthorized — provide X-Gateway-Key header"}`.
- iOS never sends this header, so it cannot talk to a key-protected gateway.
  Android sends it when the user has set a gateway key. This uses an existing
  server feature and is not a protocol change.
- `/health` is open, so it cannot tell whether the key is right. Android checks
  the key with `GET /tools` (§2.5): once per Connect and on Test Connection,
  never during the 15 s poll. `200` means accepted, `401` rejected. A rejected
  key stops the session with "Gateway key rejected" and no retries, like a
  wrong Channel token. With no key set, the header is left out, so the same
  check also says whether the gateway needs one.

### 2.2 Rate limit (`middleware.ts:107-155`)

30 requests per 60 s per client IP; `/health` and `/` are exempt. Every response
carries `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset` (epoch
seconds). Over the limit: `429 {"error":"Too many requests — try again later","retryAfter":<s>}`.

Android waits `retryAfter` seconds before it allows the next send. If the body
has no `retryAfter`, it uses the `Retry-After` header, or else 60 s. The message
that got the 429 is marked not sent, and a banner counts down the wait. The key
check (§2.1) counts toward the limit, but it runs only once per Connect.

### 2.3 `POST /chat` (`routes/chat.ts:14-66`, `types.ts:5-20`)

Request (`Content-Type: application/json`, body limit 50 MB, `index.ts:74`):

```json
{ "text": "[Mode: General] …\n\nUser: what is this?", "images": ["<base64 JPEG>"], "conversation_id": "uuid-or-absent" }
```

Response `200`:

```json
{ "text": "That's a …", "tool_calls": [ { "name": "slack_send", "result": { } } ], "conversation_id": "uuid" }
```

| Status | Body | Meaning |
| --- | --- | --- |
| 400 | `{"error":"Must provide text or images"}` | Both empty |
| 401 | see §2.1 | Missing or wrong gateway key |
| 429 | see §2.2 | Rate limited |
| 500 | `{"error":"<message>"}` | Claude or MCP failure |

Android shows each case apart (PARITY K5):

| Outcome | Banner | The message |
| --- | --- | --- |
| 401 | Gateway key rejected; the session stops | Not sent |
| 429 | Rate limited, with a countdown; sending is blocked until it ends | Not sent |
| Other 4xx / 5xx | "The Gateway couldn't answer (HTTP `<code>`)" plus its `error` text (at most 160 characters) | Sent (the gateway got it) |
| 200 that does not parse | "The Gateway sent an answer Noxi Vision can't read" | Sent |
| No answer in 120 s | The reply timeout banner | Sent |
| Connection lost | "The message didn't reach the Gateway"; the `/health` loop reconnects | Not sent |

A failure ends the wait for a reply only if it belongs to the newest message.
Reply ids are `gw-<message id>` and never edited.

- `images` holds plain base64 strings. The server labels them `image/jpeg`. iOS
  sends at most one, the latest frame, with no size threshold.
- `tool_calls[].result` can be any JSON value. The client shows only `name`, as
  badges (`TranscriptView.swift`).
- Calls are queued server-side (2 concurrent) and may loop through up to 10 tool
  iterations, so latency can be long. iOS uses a 60 s timeout
  (`ClaudeBridge.swift:218`). **Android uses 120 s.**
- Conversations live in memory with a 30 min idle TTL (`conversation.ts:4`). An
  unknown or expired `conversation_id` silently starts a **new empty history
  under the same id** (`conversation.ts:20-33`). *Reset* on the client drops the
  id.
- The gateway has its own system prompt (`index.ts:18-38`). The client still
  prepends the mode prefix (§1.3), as iOS does.
- The gateway produces **no audio**. The client speaks the reply itself
  (ElevenLabs direct, else system TTS; see §4).

### 2.4 `GET /health` (no auth) (`routes/health.ts:13-30`)

```json
{ "status": "ok", "uptime": 123.4, "mcp": { "servers": [], "totalTools": 0 },
  "skills": { "count": 0, "loaded": [] }, "conversations": 0 }
```

Gateway has no persistent connection, so "connected" means the last `/health`
succeeded. While a session is active, Android polls `/health` every 15 s. A
failed poll moves to "Reconnecting in N s" with the same backoff as Channel
mode. A `/health` that answers as the Channel server, or as neither server,
stops the session with "Wrong server" (§3).

### 2.5 Gateway endpoints not used

`GET/POST /config`, `GET /tools/health`, `GET /skills`, `POST /skills/reload`.

`GET /tools` is used only as the key check (§2.1). Its body (`{count, tools}`)
is not read.

---

## 3. Server auto-detection via `/health`

| `/health` body | Detected mode |
| --- | --- |
| `"mode": "channel"` | Channel |
| no `mode`, numeric `uptime` | Gateway |
| anything else, or a 4xx | Unknown |
| 5xx, or no answer | Not decided yet; retried with backoff |

The connection-mode setting is **Auto** (default), **Channel** or **Gateway**.

- **Auto** runs this detection on every Connect and then connects as the
  server answered. An Unknown answer stops with "Wrong server" and no retries.
  A 5xx or unreachable server shows "Reconnecting in N s" and detects again.
- **Channel** opens the WebSocket at once and asks `/health` alongside, only to
  name the server (PARITY A5). If the Gateway answers there, the session stops
  with "Wrong server" (the Gateway runs at this address) instead of failing on
  the WebSocket.
- **Gateway** asks `/health` first. If the Channel server answers, or neither
  server does, the session stops with "Wrong server".
- Test Connection follows the same rules for the selected mode and names the
  server it found.

---

## 4. ElevenLabs (client-side TTS; not a Noxi Vision server)

Used when a reply has no `audio_url` (Channel edits, Channel without a server
key, all Gateway replies) **and** the user entered an ElevenLabs key in the app.
The request is identical to iOS (`SpeechManager.swift:46-80`):

```text
POST https://api.elevenlabs.io/v1/text-to-speech/<voiceId>/stream
xi-api-key: <app key>
Content-Type: application/json
Accept: audio/mpeg
(timeout 15 s)

{ "text": "<reply>", "model_id": "eleven_flash_v2_5",
  "voice_settings": { "stability": 0.5, "similarity_boost": 0.75, "style": 0.0, "use_speaker_boost": true },
  "optimize_streaming_latency": 3 }
```

- A non-200 status or a timeout falls back to Android `TextToSpeech` in the
  app's speech-language setting (en-US by default).
- Default voice: Eldrin `6WwXjDDEMyNmFG95zycZ` on Android (since 2026-12-06),
  Rachel `21m00Tcm4TlvDq8ikWAM` on iOS. The voices are listed in PARITY.md §F.
- `optimize_streaming_latency` is sent in the body exactly as iOS sends it.
  ElevenLabs documents it as a query parameter, so it likely has no effect.
  It is kept for parity.

---

## 5. Test vectors (used by `core:network` unit tests)

```jsonc
// S→C
{"type":"status","status":"connected"}
{"type":"thinking","text":"Looking…"}
{"type":"reply","id":"vc1764859200123-1","text":"A red mug.","audio_url":"/files/tts-1764859200456.mp3"}
{"type":"reply","id":"vc1764859200123-1","text":"A red ceramic mug."}        // edit of the above
{"type":"reply","id":"vc1764859299999-2","text":"No audio this time."}       // audio_url absent
{"type":"something_new","x":1}                                               // ignored
not json                                                                      // ignored

// C→S
{"id":"android-1764859200000-1","text":"[Mode: General] You are…\n\nUser: hi","source":"iphone"}
{"id":"android-1764859200000-2","text":"[Mode: General] …\n\nUser: read this","source":"rayban","image":"/9j/4AAQ…"}

// Gateway
{"text":"…","images":["/9j/4AAQ…"]}                                          // first turn
{"text":"…","images":[],"conversation_id":"6f1c…"}                           // later turn
```

---

## 6. Server behaviors noted

| # | Behavior | Impact on Android |
| --- | --- | --- |
| Q1 | `thinking` is declared but never sent | Handled anyway (§1.2) |
| Q2 | `/files/*` bypasses auth, and the outbox is never cleaned | None. Audio URLs keep working |
| Q3 | `edit_message` does not check that the id exists | An unknown id becomes a new transcript entry |
| Q4 | The `reply` tool's `reply_to` argument is ignored. `files` are copied to the outbox, but no URL is sent to the phone (`:216-222`) | Attachments are invisible to clients (same on iOS) |
| Q5 | `Bun.spawn(['open', …])` runs at top level (`:534`). `open` exists on macOS but not on this Linux machine; Bun throws when an executable is missing from `PATH` | **Verified in Phase 1:** the channel server crashes right after startup on Linux (`ENOENT` from `Bun.spawn`). Workaround without touching the server: put an `open` shim on `PATH` (`exec xdg-open "$@"`) |
| Q6 | `/send-sms` uses AppleScript | macOS only. Not used by the app |
| Q7 | Both servers default to port 18790 | Auto-detect (§3) handles it |
| Q8 | `/token` decided "local" from the `Host` header alone, which any client can write, so anyone who reached the port could read the channel token with `Host: localhost`. **Fixed 2026-12-06, with the owner's approval:** it now also requires the connection to come from this machine (`server.requestIP`), and still requires a local `Host` (a web page whose domain points at 127.0.0.1 cannot read it either) | None. The app never calls `/token`; the token is typed or pasted in Settings |

**Server changes: Q8**, approved by the owner on 2026-12-06, **and the
assistant (§1.8) with paired phones (§1.9)**, asked for by the owner on
2026-12-07. Both are additions: a phone that knows neither works as before
against a server without `NOXIVISION_DEVICE_KEYS=required`. Every other
behavior here is left as it is.
