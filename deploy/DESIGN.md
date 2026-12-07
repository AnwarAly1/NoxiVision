# How the hosted server side is built, and why

This is the design behind `deploy/`: Claude Code and the channel server on an always-on Linux
machine (the "box"), reached by the phone through a Cloudflare Tunnel. How to install and use it
is in [docs/hosting.md](../docs/hosting.md). The decisions are numbered (D1 to D14) because the
files in `box/` refer to them.

## Rules it keeps

1. **The servers' code does not change for the box.** The box runs the channel server exactly as a
   laptop does. What the box needs is done around it: the image, a stand-in `open`, the
   supervisor.
2. **It stays out of the box's way.** One folder (`/srv/noxivision`), one compose project
   (`noxivision`), a ceiling on memory and CPU. Nothing is installed on the box itself: no packages
   and no systemd units.
3. **No secret goes into the repository, a commit, a log or a screenshot.** That covers the
   channel token, the Claude sign-in and the tunnel's token. Secrets go file to file (`scp`, or
   SSH's stdin), are compared by hash, and are never printed. `state/` on the box is mode 700.
4. **One public door, and only the app's paths through it** (D2, D13). The channel's own port is
   published on the box's `127.0.0.1` only (D9).
5. **The laptop stays the fallback.** Going back means changing one field in the app.

## Decisions

**D1. The channel moves, not the Gateway.** The channel is what the app uses every day, and its
answers come from Claude Code on the owner's subscription. So Claude Code itself runs on the box,
all the time.

**D2. The phone reaches the box through a Cloudflare Tunnel**, at a name in a zone you have on
Cloudflare (for example `https://noxivision.example.com`). `cloudflared` runs in the same compose
project, keeps an outbound connection to Cloudflare, and brings the requests for the public name to
the gate (D13). No port is opened on the box or its network, the phone needs no VPN, and the
address stays the same when the box changes. The app speaks `https` and `wss` (Settings → Server →
HTTPS). The laptop reaches the box over SSH for `noxivision.sh`.

What it costs:

- **Cloudflare sees the traffic.** It ends TLS, so the token, the pictures and the words pass
  through Cloudflare unencrypted, as for any site behind Cloudflare.
- **A door to a Claude session is on the internet.** It is guarded by the channel token on every
  request (128 random bits), by the gate (only the app's paths), and by D3 (Claude there can
  answer, and do nothing else). A leaked token is replaced in a few minutes.
- **It depends on Cloudflare**, and on outbound connections from the box to Cloudflare (port 7844).

**D3. The box's Claude answers the phone, and acts only with the owner's yes.** (Until 2026-12-07
it could answer and do nothing else; D15 and D16 say what changed and why.)

- **Flags** (`bin/run-claude`): `--tools Read` leaves Read as the only built-in tool; MCP tools
  are not affected. `--permission-mode default` asks about anything not allowed in advance, and
  the channel relays the question to the owner's phone (D15).
- **Managed settings** (`/etc/claude-code/managed-settings.json` in the image) outrank every other
  settings file. They allow the channel's `reply` and `edit_message`, the phone's tools (which
  confirm calls, texts and replies on the phone themselves) and Read of the inbox. They deny
  shell, edit and web tools, whatever the phone answers, and disable bypass mode. The owner's
  claude.ai connectors (Gmail, Google Calendar…) are on; each of their tools is asked on the
  phone. They also approve the `noxivision` server from `.mcp.json`.
- **Users and files:** the session runs as an unprivileged user with no capabilities. Its working
  folder is read-only, and the channel's code belongs to root.

If the token leaked, whoever had it would still need a paired phone (D16), and even then would get
a chat with Claude that asks the owner's phone before it sends or changes anything: never a shell.

**D4. One compose project, one folder.** The service's image holds Bun, Claude Code (both pinned in
the `Dockerfile`), tmux, the channel and its packages. Beside it run two small containers from
pinned images: the gate (D13) and the tunnel (D14). The folder holds the release, the box's
settings and all state. Docker restarts the container after a crash or a reboot
(`restart: unless-stopped`). Inside, `bin/supervisor` keeps one Claude Code session in tmux:

- It starts the session again when it ends.
- It starts a fresh session when a channel that was answering stops answering (3 checks, 90 s).
- It deletes pictures older than 7 days.
- Optionally, it starts a fresh session every day at `RESTART_DAILY_AT`.

Its log is `noxivision.sh logs`. The live session is `noxivision.sh attach`.

**D5. Signed in once, inside the container.** The owner attaches, runs Claude Code's sign-in, and
opens its link on the laptop. Claude Code then keeps the sign-in in
`state/claude/.credentials.json` (`CLAUDE_CONFIG_DIR`). It moves with the folder, so a move needs no
new sign-in. Nothing about it is committed or printed. The box's session shares the
subscription's usage limits with the laptop's.

**D6. The same channel token.** `noxivision.sh copy-token` copies the laptop's token file to the
box, compares the two by hash, and restarts the service. The app keeps its token, so only the host
changes.

**D7. Deploying: a push from the laptop.** `noxivision.sh push` takes the **committed** `channel/`
and `deploy/box/` (a `git archive`) and sends them to `/srv/noxivision/release`. It keeps the
release before it in `release.previous` and rebuilds the image on the box. It then checks
`/health` the way the phone will. `noxivision.sh rollback` swaps the two releases back. To update
Claude Code or Bun, change the version in the `Dockerfile`, commit and push.

**D8. No browser on the box.** The channel server opens its dashboard in a browser at startup,
unless `NOXIVISION_NO_BROWSER` is set or no opener (`open`, `xdg-open`) is installed. Older
channel versions stopped when `open` was missing, so the image also has `bin/open`, which does
nothing, first on `PATH`.

**D9. The channel's port only on the box's `127.0.0.1`.** The gate reaches the channel over the
project's own Docker network, so the published port is only for checks on the box
(`NOXIVISION_BIND=127.0.0.1` in `.env`; `set-tunnel-token` sets it). Docker's own rules go around
the host's firewall, so the port is never published on every interface. A LAN address there
(`move <box> <address>`) is only for a phone on the box's LAN.

**D10. The supervisor answers the development-channels warning.** Claude Code shows "WARNING:
Loading development channels" on **every** start with `--dangerously-load-development-channels`,
and nothing turns it off. With nobody at the box, the session would wait there forever. The
supervisor answers it with "I am using this for local development", Claude Code's documented
answer. It does so only when the dialog lists `server:noxivision`, and only once per session
start. Any other dialog is left for the owner: the first-run screens, folder trust, anything new
after an update. It shows up in the log as "the channel has not answered in the 3 minutes since
the session started".

**D11. Moving is one command.** The folder is the whole service, so `noxivision.sh move` copies
it, proves the copy identical, writes the new box's user ids into `.env`, and starts it there. The
tunnel's token moves with it, so the phone's address does not change.

**D12. `/token` answers only on the machine itself.** The channel gives its token only to a
request from `127.0.0.1` or `::1` whose `Host` header is `localhost` or `127.0.0.1`. Behind the gate every caller is
the gate, and the gate does not pass `/token` on, so it is refused twice over.

**D13. The gate: only the app's paths.** A Caddy container (`gate/Caddyfile`) stands between the
tunnel and the channel. It passes exactly `/health`, `/ws`, `/upload`, `/message` and `/activity`
(case and all) to the channel, and answers 404 to everything else:

- `/`, `/files/` and `/local-ip`, which the channel serves without a token;
- `/token`, `/config/tts` and `/send-sms`;
- anything a later channel adds.

Because `/files/` is closed, the channel's ElevenLabs audio can't reach the phone through the
tunnel; the phone reads replies with its own voice.

It also marks every answer `Cache-Control: no-store`, so Cloudflare keeps nothing. It refuses
uploads over 25 MB, and it logs errors only, never requests, because a URL can carry `?token=`.
It runs as the box user, read-only, without capabilities, with 128 MB at most, and publishes no
port.

**D14. `cloudflared` in the project, its token in the folder.** The pinned `cloudflare/cloudflared`
image runs `tunnel run`. Its token comes from `state/cloudflared/token` (mode 600, mounted
read-only), never from `.env`, a command line or a log. The tunnel's public name and target
(`http://gate:8080`) live in Cloudflare. It runs as the box user, read-only and without
capabilities. It shares a network with the gate only, so it cannot reach the channel around the
gate. It starts only with `COMPOSE_PROFILES=tunnel` in `.env`, so everything else runs before the
token exists. `noxivision.sh create-tunnel` (with a Cloudflare API token) or `set-tunnel-token`
(with a tunnel token from the dashboard) sets it up; the token goes over SSH's stdin and is
compared by hash.
**Never two boxes at once.** Two `cloudflared` with one token share the requests between them, so
half would go to the other box. `move` stops the old box first, and turns its tunnel off in its
`.env` once the new box answers.

**D15. Permission prompts go to the phone.** (2026-12-07) The owner wanted Claude to read and send
email, manage the calendar and act on the phone, each action confirmed "both voice and tap". The
channel declares `claude/channel/permission`, so Claude Code (2.1.323 and later) sends it each
prompt it would show in the terminal; the channel sends it to the phone (`confirm`), which shows
it as a sheet or a notification and reads it out, and the first answer from the phone or the
terminal wins. No answer in 2 minutes is no. A tool that only reads may be allowed for good from
the phone; the phone keeps that list and answers those prompts itself. Denied tools (D3) are
refused before any prompt, so the phone can never allow a shell. A server never approves its
own tools, so the channel's and the phone's tools are allowed in advance; the phone confirms
calls, texts and replies itself.

**D16. Only paired phones.** (2026-12-07) With prompts answered from the phone, the token alone
would be one secret between the internet and the owner's mail. So the channel here runs with
`NOXIVISION_DEVICE_KEYS=required`: every request from outside the container must also be signed by
a phone the channel has paired, with a P-256 key kept in the phone's secure hardware (Android
Keystore, Secure Enclave). The first phone to connect pairs; later ones only while
`noxivision.sh pair [minutes]` holds pairing open (10 minutes by default). `noxivision.sh devices`
lists them, `noxivision.sh unpair <id|all>` forgets them. Commands run inside the container
(`ask`, the health checks) come from 127.0.0.1 and need only the token; the gate reaches the
channel over the compose network, so a request through the tunnel never counts as local.
