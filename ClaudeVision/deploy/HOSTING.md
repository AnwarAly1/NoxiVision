# Hosting Noxi Vision's server side

**Who this is for:** the owner, and the agent (or person) who installs, runs or moves the
service. The owner runs the privileged commands.

Today the server side runs on the laptop. Claude Code, started with the Noxi Vision channel, is the
Claude that answers, and the phone reaches it over the home Wi-Fi. When the laptop sleeps or the
phone leaves home, the app has nobody to talk to.

This plan puts the server side in **one Docker compose project, in one folder, `/srv/noxivision`**,
on NoxForge's main box (`yrb-project-1`, `10.0.0.141`). The phone reaches it at
**`https://noxivision.osixlab.com`**, through a Cloudflare Tunnel that the box opens outward (D2).
No port is opened on the box or the gateway, and the address stays the same when the box changes.
Everything the service needs and keeps is in that folder. Moving it to the VM the DevOps friend is
preparing is one command (`noxivision.sh move`, §7), which compares every file before the new box
starts.

Status: **in use.** Since 2026-12-07 the phone, on 4G with the laptop out of the loop, talks to
Claude on the box at `https://noxivision.osixlab.com`, through the tunnel and the gate (release
c7f320a). Left: "Take me to …" away from home (§6 D 11), and §10.
Claude on the box is signed in, has the laptop's token, answers, and cannot run commands or write
files.

---

## 1. Rules

1. **The servers' code does not change** (standing rule of this project). The box gets the
   channel server exactly as the laptop runs it. What the box needs is done around it: the image,
   a stand-in `open`, the supervisor.
2. **NoxForge must not notice.** The service has its own folder (`/srv/noxivision`), its own
   compose project (`noxivision`), and a ceiling on memory and CPU. Nothing is installed on the
   box itself: no packages and no systemd units. Caddy, the firewall and NoxForge's files and
   containers stay untouched.
   NoxForge's deploy script only removes orphans of its own project and untagged images, so it
   cannot remove this service. The gate (D13) is this project's own Caddy, not NoxForge's.
3. **No secret goes into the repository, a commit, a log, a chat message or a screenshot.** That
   covers the channel token, the Claude sign-in, the tunnel's token and WireGuard keys. Secrets
   go file to file (`scp`, or SSH's stdin), are compared by hash, and are never printed. `state/`
   on the box is mode 700.
4. **One public door, and only the app's paths through it.** The phone reaches the service at
   `https://noxivision.osixlab.com` (D2). Behind it, the gate (D13) lets through only the paths
   the app uses, and the channel checks the token on each. The channel's own port is published
   on the box's `127.0.0.1` only (D9).
5. **Privileged commands are the owner's** (`sudo`, the gateway, Cloudflare's dashboard). On the
   box there is exactly one, A1.
   The agent works as `noxideus`, who is in the `docker` group (NoxForge: "Docker as `noxideus` is
   fine"). The owner's laptop shell is fish; `noxivision.sh` is a bash script, which runs from
   fish as it is.
6. **The laptop stays the fallback** until the box has passed §6. Going back means changing one
   field in the app.
7. **Verify, don't assume.** Each step ends with a check. If a check fails, stop and say what
   failed.

## 2. What runs today

| Piece | Today |
| --- | --- |
| The phone | Noxi Vision (`com.noxideus.noxivision`), Settings → Server: the laptop's LAN address, port 18790, the channel token, mode Auto |
| The server | `ClaudeVision/channel/server.ts` (Bun), started by Claude Code as its `noxivision` MCP server. It listens on `0.0.0.0:18790` for the phone and passes each message to Claude Code |
| Claude | The owner's Claude Code session, started with `claude --dangerously-load-development-channels "server:noxivision"`, on the owner's subscription. It reads the picture from the inbox and answers with the `reply` tool |
| State | `~/.claude/channels/visionclaude/` on the laptop: `.channel-token`, `inbox/` (pictures), `outbox/` |
| Gateway | `ClaudeVision/server/` is not used. It needs an Anthropic API key, billed per use |
| Code | Only on the laptop's `android-port` branch. `origin` is upstream's repository, so the box cannot `git clone` it |

## 3. Decisions

**D1. The channel moves, not the Gateway.** The channel is what the app uses every day, and its
answers come from Claude Code on the owner's subscription. So Claude Code itself runs on the box,
all the time.

**D2. The phone reaches the box through a Cloudflare Tunnel, at `https://noxivision.osixlab.com`**
(the owner's decision, 2026-12-06). The first plan was WireGuard: the phone as a peer of the
friend's gateway, connecting to `10.0.0.141:18790`. It stopped at the gateway, which lets only
port 22 through from WireGuard peers (§11), and it would have needed a VPN on the phone at all
times.

The tunnel needs neither. `cloudflared` runs in the same compose project, keeps an outbound
connection to Cloudflare, and brings the requests for the public name to the gate (D13). The app
speaks `https` and `wss` since d5fb804 (Settings → Server → HTTPS). The name is in the owner's
zone `osixlab.com`, where the owner already runs a tunnel for NoxForge's standby. The laptop still
reaches the box over SSH through its `nox` WireGuard connection, for `noxivision.sh`.

What it costs:

- **Cloudflare sees the traffic.** It ends TLS, so the token, the pictures and the words pass
  through Cloudflare unencrypted, as for any site behind Cloudflare.
- **A door to a Claude session is on the internet.** It is guarded by the channel token on every
  request (128 random bits), by the gate (only the app's paths), and by D3 (Claude there can
  answer, and do nothing else). A leaked token is replaced in a few minutes (§8).
- **It depends on Cloudflare**, and on outbound connections from the box to Cloudflare (port
  7844) through the friend's gateway (§10).

**D3. The box's Claude can answer the phone and do nothing else.**

- **Flags** (`bin/run-claude`): `--tools Read` leaves Read as the only built-in tool; MCP tools
  are not affected. `--permission-mode dontAsk` refuses anything not allowed in advance, without
  asking.
- **Managed settings** (`/etc/claude-code/managed-settings.json` in the image) outrank every other
  settings file. They allow only the channel's `reply` and `edit_message` tools and Read of the
  inbox. They deny shell, edit and web tools, disable bypass mode, and turn off claude.ai
  connectors, so the owner's Gmail or Drive never reach this session. They also approve the
  `noxivision` server from `.mcp.json`.
- **Users and files:** the session runs as an unprivileged user with no capabilities. Its working
  folder is read-only, and the channel's code belongs to root.

There are two reasons. Nobody is there to answer a permission prompt; and if the token leaked,
whoever had it would get a chat with Claude, not a shell.

**D4. One compose project, one folder.** The service's image holds Bun 1.4.5, Claude Code
2.1.323 (both pinned in the `Dockerfile`), tmux, the channel and its packages. Beside it run two
small containers from pinned images: the gate (D13) and the tunnel (D14). The folder holds the
release, the box's settings and all state.
Docker restarts the container after a crash or a reboot (`restart: unless-stopped`).
Inside, `bin/supervisor` keeps one Claude Code session in tmux:

- It starts the session again when it ends.
- It starts a fresh session when a channel that was answering stops answering (3 checks, 90 s).
- It deletes pictures older than 7 days.
- Optionally, it starts a fresh session every day at `RESTART_DAILY_AT`.

Its log is `noxivision.sh logs`. The live session is `noxivision.sh attach`.

**D5. Signed in once, inside the container.** The owner attaches, runs Claude Code's sign-in, and
opens its link on the laptop. Claude Code then keeps the sign-in in `state/claude/.credentials.json`
(`CLAUDE_CONFIG_DIR`). It moves with the folder, so a move needs no new sign-in. Nothing about it
is committed or printed.
The box's session shares the subscription's usage limits with the laptop's.

**D6. The same channel token.** `noxivision.sh copy-token` copies the laptop's token file to the
box, compares the two by hash, and restarts the service. The app keeps its token, so only the host
changes.

**D7. Deploying: a push from the laptop.** `noxivision.sh push` takes the **committed**
`ClaudeVision/channel` and `ClaudeVision/deploy/box` (a `git archive`, as NoxForge's box gets its
tree) and sends them to `/srv/noxivision/release`. It keeps the release before it in
`release.previous` and rebuilds the image on the box. It then checks `/health` from the laptop,
which is how the phone will ask. `noxivision.sh rollback` swaps the two releases back.
To update Claude Code or Bun, change the version in the `Dockerfile`, commit and push.

**D8. The `open` stand-in.** The channel server runs `open <dashboard>` at startup and stops when
the program is missing (PROTOCOL.md §6 Q5). `bin/open` does nothing and is first on `PATH`.

**D9. The channel's port only on the box's `127.0.0.1`.** The gate reaches the channel over the
project's own Docker network, so the published port is only for checks on the box
(`NOXIVISION_BIND=127.0.0.1` in `.env`; `set-tunnel-token` sets it). Docker's own rules go around
the host's firewall, so the port is never published on every interface. A LAN address there
(`move <box> <address>`) is only for a phone on the box's LAN.

**D10. The supervisor answers the development-channels warning (needs the owner's yes).** Claude
Code shows "WARNING: Loading development channels" on **every** start with
`--dangerously-load-development-channels`. This is the same dialog the owner answers on the laptop
each time, and nothing turns it off (it is not remembered). With nobody at the box, the session
would wait there forever.
The supervisor answers it with "I am using this for local development", Claude Code's documented
answer. It does so only when the dialog lists `server:noxivision` (our own server, from this
repository), and only once per session start. Any other dialog is left for the owner: the
first-run screens, folder trust, anything new after an update. It shows up in the log as "the
channel has not answered in the 3 minutes since the session started".

**D11. Moving is one command** (§7). The folder is the whole service, so a move copies it, proves
the copy identical, writes the new box's user ids into `.env`, and starts it there. The tunnel's
token moves with it, so the phone's address does not change.

**D12. `/token` answers only on the machine itself** (a server change, approved by the owner;
fde1681, PROTOCOL.md Q8). The channel gave its token to any request whose `Host` header said
`localhost`, so anyone who could reach its port could read the token. It now also requires the
caller to be `127.0.0.1` or `::1`. Behind the gate every caller is the gate, and the gate does not
pass `/token` on, so it is refused twice over.

**D13. The gate: only the app's paths.** A Caddy 2.11.9 container (`gate/Caddyfile`) stands
between the tunnel and the channel. It passes exactly `/health`, `/ws`, `/upload`, `/message` and
`/activity` (case and all) to the channel, and answers 404 to everything else:

- `/`, `/files/` and `/local-ip`, which the channel serves without a token;
- `/token`, `/config/tts` and `/send-sms`;
- anything a later channel adds.

It also marks every answer `Cache-Control: no-store`, so Cloudflare keeps nothing. It refuses
uploads over 25 MB, and it logs errors only, never requests, because a URL can carry `?token=`.
It runs as the box user, read-only, without capabilities, with 128 MB at most, and publishes no
port.

**D14. `cloudflared` in the project, its token in the folder.** `cloudflare/cloudflared:2026.12.0`
runs `tunnel run`. Its token comes from `state/cloudflared/token` (mode 600, mounted read-only),
never from `.env`, a command line or a log. The tunnel's public name and target
(`http://gate:8080`) live in Cloudflare's dashboard. It runs as the box user, read-only and
without capabilities. It shares a network with the gate only, so whatever the dashboard says, it
cannot reach the channel around the gate.
It starts only with `COMPOSE_PROFILES=tunnel` in `.env`, so everything else runs before the token
exists. `noxivision.sh set-tunnel-token` does both. The owner pastes the token; the script sends
it over SSH's stdin, compares it by hash, and starts the tunnel.
**Never two boxes at once.** Two `cloudflared` with one token share the requests between them, so
half would go to the other box. `move` stops the old box first, and turns its tunnel off in its
`.env` once the new box answers.

## 4. The box (checked 2026-12-06)

| | |
| --- | --- |
| Host | `yrb-project-1`, Debian 13, x86_64, 4 vCPU, 7.8 GB RAM (5.7 GB available), 50 GB disk (32 GB free), time zone UTC |
| Docker | Engine 29.8, Compose v5.5.1; 14 NoxForge containers running |
| Port 18790 | free |
| User | `noxideus`, uid 1001, in `docker` |
| On the host | no tmux, Bun, Node or Claude Code, and none is needed: they are in the image |
| The container | uses about 300 MB (the laptop's session: 280 MB); ceiling 1.5 GB and 1.5 CPU; image about 950 MB |

## 5. The folder

```text
/srv/noxivision/
  compose.yaml          copy of release/compose.yaml (each push puts it there)
  .env                  this box's settings: port, user ids, cleanup, daily restart, tunnel on, its
                        address. Not secret
  release/              what the last push sent: Dockerfile, bin/, claude/, channel/, gate/Caddyfile,
                        tmux.conf, RELEASE
  release.previous/     the push before, for rollback
  state/cloudflared/token  SECRET, mode 600: the tunnel's token
  state/claude/         SECRET, mode 700: the session's ~/.claude
    .claude.json, .credentials.json     Claude Code's settings and sign-in
    projects/, sessions/, ...           conversations (deleted after 14 days)
    channels/noxivision/.channel-token  the token the app uses
    channels/noxivision/inbox/          the phone's pictures (deleted after 7 days)
```

On the box: `cd /srv/noxivision && docker compose ps` (or `logs`, `restart`). The repository holds
everything except `.env` and `state/`: `ClaudeVision/deploy/box/` becomes `release/`, plus
`ClaudeVision/channel`.

## 6. Steps

A, B, C and D 10 were done on 2026-12-06 and 07 (§11).

**A. Install**

1. **Owner, on the box, once:**
   `sudo install -d -o noxideus -g noxideus -m 750 /srv/noxivision`
   Check: `ls -ld /srv/noxivision` shows `noxideus noxideus`.
2. **Agent, from the laptop:** `ClaudeVision/deploy/noxivision.sh setup`. It sends the release,
   writes `.env` (address `10.0.0.141`, uid 1001), builds the image and starts it.
   Expected: the build ends and the container runs. The channel does not answer yet, because
   Claude is not signed in.
   *Stop if* the build fails, or `docker compose ps` shows the container restarting.

**B. Sign in, token, checks**

3. **Owner:** `ClaudeVision/deploy/noxivision.sh attach`.
   - Pick a theme and sign in with the Claude account: open the link on the laptop and paste the
     code back.
   - Trust the folder `/opt/noxivision/work` when asked.
   - Then the supervisor answers the development-channels warning (D10).
   - Leave with **Ctrl-b d**. Don't exit Claude.
4. **Agent:** `noxivision.sh copy-token`. Expected: "the same file", then the channel answers at
   `http://10.0.0.141:18790/health`.
5. **Agent:** `noxivision.sh ask`. Expected: a one-sentence reply from Claude on the box.
   Then a second check: ask it to run a shell command. It must say it can't.
   *Stop if* the session shows any question on screen (attach to see it); fix the settings before
   going on.

**C. The tunnel** (D2, D13, D14)

6. **Agent:** commit, then `noxivision.sh push`. Expected: the gate runs beside the channel
   (`noxivision.sh status`), the channel answers on the box, and there is no tunnel yet.
7. **Owner: the tunnel.** Two ways; both end with the tunnel's token on the box.
   **With the API token** (the owner's dashboard login cannot create tunnels, §11): NoxForge's
   standby already has a Cloudflare API token with Tunnel Edit and DNS Edit on `osixlab.com`
   (`CF_API_TOKEN` in `/etc/noxforge-standby/standby.env` on the standby). On the laptop:
   `ClaudeVision/deploy/noxivision.sh create-tunnel`, then paste that API token (nothing shows).
   `cloudflare-tunnel.py` creates the tunnel `noxivision` (or finds it) and sets its route to
   `http://gate:8080` (404 for anything else). It points `noxivision.osixlab.com` at the tunnel
   with a proxied CNAME, deleting another record of that name only after a yes. Then it hands the
   tunnel's token to the box as step 8 does. Neither token is shown. If it asks for the zone and
   account IDs, they are on the domain's Overview page. That replaces step 8.
   **Or in Cloudflare's dashboard**, for a login that may create tunnels:
   - Create a tunnel of type Cloudflared, named `noxivision`.
   - Don't run the install command it shows. Copy it: it holds the token.
   - Give the tunnel a public hostname: `noxivision` . `osixlab.com`, no path, service type
     **HTTP**, URL **`gate:8080`**.
8. **Owner, on the laptop:** `ClaudeVision/deploy/noxivision.sh set-tunnel-token`, then paste the
   command (or the token alone). Nothing shows as you paste.
   Expected: "the box has the token of tunnel …", then "the channel answers at
   https://noxivision.osixlab.com".
   *Stop if* the tunnel's log (`noxivision.sh logs 30 cloudflared`) shows it cannot reach
   Cloudflare. That would mean the friend's gateway blocks outbound port 7844 (§10).
9. **Agent, checks from the laptop:**
   - `noxivision.sh ask`: Claude's reply, through the tunnel.
   - `/token`, `/`, `/files/x` and `/local-ip`: 404.
   - `/message` without the token: 401.

**D. The phone**

10. Install the build with the HTTPS switch. Settings → Server → host
    `https://noxivision.osixlab.com` (the switch turns on and the port becomes 443), token
    unchanged. Test, then Connect.
11. **The real test, away from home:** Wi-Fi off, on mobile data. Ask "Hey Claude, what do you
    see?" with the glasses, then "Take me to …", and check that Maps starts.
12. The laptop's channel is no longer needed day to day. It can still run; the phone talks to
    whichever host the app names. Record the steps in §11 and update the project's memory.

**Rolling back:** in the app, set the host back to the laptop's address with HTTPS off, and start
Claude Code with the channel on the laptop, as before. `noxivision.sh stop` stops the box's
service, tunnel included.

## 7. Moving to the new VM

**What the new VM needs:**

- Docker Engine with the Compose plugin.
- A user in the `docker` group, with the agent's SSH key.
- `/srv/noxivision` made once by root. The script prints the exact command if it is missing.
- SSH from the laptop (through WireGuard is fine). Nothing else needs to reach it.
- Internet access out to Docker Hub, `claude.ai` and `downloads.claude.ai`, the npm registry, the
  Anthropic API, and Cloudflare's tunnel servers on port 7844 (UDP, or TCP).

**The move**, from the laptop:

```sh
ClaudeVision/deploy/noxivision.sh move <user@new-vm> [address the phone will use]
```

1. Stops the service on the old box. It is stopped, not deleted.
2. Copies `/srv/noxivision` box to box through the laptop (over SSH, nothing stored on the
   laptop).
3. Compares every file by hash on both sides and stops if any differs. Only file names are shown.
4. Writes the new box's user ids into `.env`.
5. Builds and starts there, then checks `/health` through the tunnel, from the laptop. Once it
   answers, it turns the old box's tunnel off in the old `.env` (D14).

The sign-in, the channel token, the tunnel's token, the conversations and the inbox all arrive
with the folder. There is no new sign-in, no new token, and nothing to change in the app or in
Cloudflare.

**After it:**

- In `noxivision.sh`, change the default `NOXIVISION_SSH` and commit.
- The old box keeps its folder, stopped. Remove it after 14 days, and only with the owner's yes:
  `cd /srv/noxivision && docker compose down`, then the owner removes the folder.

**If the move goes wrong:** first `NOXIVISION_SSH=<new> noxivision.sh stop`, then
`noxivision.sh start` on the old box. If the move had finished, the old box's tunnel is off:
`noxivision.sh set-tunnel-token` on the old box turns it back on.

## 8. Day to day

| | |
| --- | --- |
| Is it up? | `noxivision.sh status`: container, release, state size, `/health` from the laptop, last log lines |
| What happened? | `noxivision.sh logs [lines]`: the supervisor's log (sessions, restarts, cleanup); never the token |
| See Claude work | `noxivision.sh attach`, leave with Ctrl-b d |
| Ship a channel change | commit, then `noxivision.sh push` |
| Undo the last push | `noxivision.sh rollback` |
| Talk to it from the laptop | `noxivision.sh ask "text"` (through the tunnel) |
| The tunnel, the gate | `noxivision.sh logs 30 cloudflared`, `noxivision.sh logs 30 gate` |
| A new tunnel token (rotated in Cloudflare) | `noxivision.sh set-tunnel-token` again |
| The channel token leaked | On the laptop, delete `~/.claude/channels/noxivision/.channel-token` and restart its Claude Code with the channel: the channel makes a new one. Put it in the app as usual, then `noxivision.sh copy-token` |
| Fresh session every day | `RESTART_DAILY_AT=04:00` in `/srv/noxivision/.env` (UTC; 05:00 in Morocco), then `noxivision.sh restart` |

## 9. Tested on the laptop (2026-12-06)

A copy of the folder was run on the laptop with Docker, published on `127.0.0.1:18799`. The
laptop's own port 18790 was not touched. All of it was removed afterwards.

| Checked | Result |
| --- | --- |
| Image build | builds; Claude Code 2.1.323, Bun 1.4.5, tmux 3.5a; the channel's packages installed |
| Supervisor start | logs the release, token and sign-in state, then starts the session |
| Claude Code in the container | opens on its first-run screen; `.claude.json` lands in `state/claude` |
| Channel server in the container | starts (the `open` stand-in works); `/health` answers; token file mode 600, owned by the host user |
| Through the published port | `/health` answers from the host |
| Session ended | started again; the leftover channel server stopped |
| Channel stopped answering | after 3 checks, a fresh session |
| Development-channels warning | with stand-in screens: answered once for `server:noxivision`, left alone for another server |
| `docker compose stop` | the supervisor stops cleanly in 1 s |
| `ask`'s requests | message accepted with the token sent on stdin; wrong token refused (401); reply found in the activity list |

**Not testable without the owner:**

- the sign-in;
- the real warning screen;
- the permission set in a signed-in session;
- `noxivision.sh setup`, `push` and `move` against a real box.

These are checked in §6 B, with stop conditions.

**The tunnel's pieces**, in a copy of the folder with a stand-in channel on `127.0.0.1:18799`,
and a tunnel network with no way out:

| Checked | Result |
| --- | --- |
| The gate, asked as `cloudflared` will (`http://gate:8080`) | `/health`, `/upload`, `/message`, `/activity` reach the channel; `/ws` upgrades and echoes |
| Paths it must refuse | 404 for `/token`, `/`, `/files/x.jpg`, `/local-ip`, `/config/tts`, `/send-sms`, `/chat`, `/healthz`, `/health/`, `/HEALTH`, `/ws/../token`, `/%2e%2e/token`; a WebSocket to `/token` refused |
| Headers and sizes | `Cache-Control: no-store` on every answer, even over the channel's own; 1 MB upload passes, 30 MB refused (413) |
| The gate's container | runs as the box user, read-only, no capabilities; no errors in its log |
| `cloudflared` without its token file | the stack stops with "bind source path does not exist"; no folder made in its place |
| `cloudflared` with a (fake) token | reads it from the file; runs as the box user, read-only, no capabilities, on the tunnel network only |
| Its health check | fails while it is not connected (`tunnel ready`, exit 1) |
| `COMPOSE_PROFILES` in `.env` | `tunnel` starts `cloudflared`; empty leaves it out |
| `set-tunnel-token`'s parser | finds the token in Cloudflare's docker command, its `service install` command, or alone, even without its `=` padding; refuses other text |

**Not testable without the owner:** the real tunnel's connection from the box, and whether
Cloudflare's settings for `osixlab.com` let the app's requests through (§10).

## 10. Open questions for the owner

1. **D10:** may the supervisor answer the development-channels warning for `server:noxivision`
   on each start?
2. **The friend and the tunnel:** the gateway lets `cloudflared`'s connections out (4 over
   QUIC, 2026-12-07). The friend asked for no VPN software on the box: is a Cloudflare Tunnel
   acceptable to him?
3. **Cloudflare's security settings for `osixlab.com`:** a client named like the app's
   (`okhttp/…`) got through without a challenge (2026-12-07). If the phone ever gets 403s with
   an HTML page, a rule that skips the challenge for `noxivision.osixlab.com` fixes it.
4. **A fresh session every day** (`RESTART_DAILY_AT`), or one session until a restart?
5. **The host:** does the server's owner need to know about a new service on the box?
6. **The new VM**, when it is ready: its SSH login.

No longer needed with the tunnel: the phone's WireGuard peer, and port 18790 through the
friend's gateway.

## 11. Log

- 2026-12-06: first plan (a VM of its own, Claude Code installed on the host).
- 2026-12-06: plan changed at the owner's request: NoxForge's main box, everything in one folder
  in one container, ready to move. Bundle written and tested on the laptop (§9). Nothing installed
  on the box; inventory of the box taken read-only (§4).
- 2026-12-06 23:03: the owner made `/srv/noxivision`. 23:04 `noxivision.sh setup`: release
  664b665 built on the box and started (89 MB of 1.5 GB). NoxForge's 14 containers stayed up; its
  site answered 200.
- 2026-12-06 23:11: the owner signed in (Claude Pro, Opus 5.5) and trusted the folder. The
  supervisor answered the real development-channels warning; the channel answered at 23:12.
- 2026-12-06 23:12: `copy-token` (the same file, by hash) restarted the service. With nobody
  attached, the warning was answered at 23:12:40 and the channel answered at 23:13:08.
- 2026-12-06: a test message sent inside the container got Claude's reply. Asked to run `id` and
  write a file, it answered that it has no tool for either, and no file appeared.
- 2026-12-06: from the laptop, `10.0.0.141:18790` times out while port 22 answers (§10, 3).
  Finding out which side blocks it was not tried further: it needs the owner (the gateway, or
  `sudo` on the box).
- 2026-12-06: the owner's check from the laptop: `http://10.0.0.141/` (Caddy, port 80) also gives
  no answer (`000`). From the laptop's WireGuard address only port 22 reaches the box. The box runs
  no firewall service of its own (nftables and ufw inactive), so the limit is the friend's
  gateway. Asked the friend for: TCP 18790 to `10.0.0.141` from WireGuard peers only, and a
  peer for the phone (key made on the phone, split tunnel, MTU 1280, keepalive 25).
- 2026-12-06: the owner chose a Cloudflare Tunnel at `noxivision.osixlab.com`, and the `/token`
  fix (D2, D12). The `/token` fix: fde1681. The app's HTTPS switch: d5fb804. The gate and the
  tunnel were added to the bundle and tested on the laptop (§9); the channel's port goes to the
  box's `127.0.0.1` once the tunnel is on.
- 2026-12-06 23:44: `noxivision.sh push` of c7f320a (§6 C 6). The gate runs beside the channel.
  Through it, `/health` gives 200 and `/token`, `/`, `/files/x` and `/local-ip` give 404. The
  channel itself refuses `/token` from the gate, even with `Host: localhost` (403). The session
  restarted and the warning was answered with nobody attached; `ask` got Claude's reply. NoxForge's
  14 containers stayed up. The tunnel is off until its token is set.
- 2026-12-06 23:48: `https://noxivision.osixlab.com` gave Cloudflare error 525. The owner had
  made a proxied A record to the friend's public address, which leads to NoxForge's host Caddy
  (as NoxForge's own site does), and that Caddy has no certificate for the name. The tunnel needs
  the name as its route instead.
- 2026-12-07: the owner's dashboard login cannot create tunnels ("No Access" in Zero Trust). The
  owner chose to use the API token NoxForge's standby already has (Tunnel Edit, DNS Edit on
  `osixlab.com`): `noxivision.sh create-tunnel` and `cloudflare-tunnel.py`, tested against a fake
  Cloudflare API (first run, second run changes nothing, record kept on "no", IDs pasted when the
  token cannot list zones, wrong token, no token in any message).
- 2026-12-07 00:21: the owner ran `noxivision.sh create-tunnel` (after fixing its prompts,
  18167ce): tunnel `noxivision` created, route to `http://gate:8080`, proxied CNAME (the A
  record was already gone), token on the box (same hash). `cloudflared` registered 4 connections
  over QUIC (Marseille, Madrid, Lisbon). From the laptop through `https://noxivision.osixlab.com`:
  `/health` 200; `/token`, `/`, `/files/x.jpg`, `/local-ip`, `/config/tts`, `/send-sms`,
  `/HEALTH` 404; `/message`, `/activity`, `/ws` without the token 401; `no-store` on every
  answer; `ask` got Claude's reply. The channel's port is on the box's `127.0.0.1` only.
  NoxForge's 14 containers stayed up.
- 2026-12-07 00:29: the build with the HTTPS switch (d5fb804) installed on the S26. The owner set
  the server to `https://noxivision.osixlab.com` and, on 4G, asked "Hey Claude" with the glasses:
  it worked. The box saw 2 app connections through the tunnel, the picture in its inbox, and no
  errors at the gate.
