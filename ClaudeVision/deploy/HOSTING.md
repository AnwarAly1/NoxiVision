# Hosting Noxi Vision's server side

**Who this is for:** the owner, and the agent (or person) who installs, runs or moves the
service. The owner runs the privileged commands.

Today the server side runs on the laptop. Claude Code, started with the Noxi Vision channel, is the
Claude that answers, and the phone reaches it over the home Wi-Fi. When the laptop sleeps or the
phone leaves home, the app has nobody to talk to.

This plan puts the server side in **one Docker container, in one folder, `/srv/noxivision`**, on
NoxForge's main box (`yrb-project-1`, `10.0.0.141`), reached through the same WireGuard gateway.
Everything the service needs and keeps is in that folder. Moving it to the VM the DevOps friend is
preparing is one command (`noxivision.sh move`, §7), which compares every file before the new box
starts.

Status: **installed on the box and answering there; not yet reachable from outside the box.**
Claude on the box is signed in, has the laptop's token, answers, and cannot run commands or write
files. Port 18790 on `10.0.0.141` times out from the laptop through WireGuard while port 22 works,
so something between the two lets port 22 through but not 18790 (§10, question 3). The phone
waits for that.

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
   cannot remove this service.
3. **No secret goes into the repository, a commit, a log, a chat message or a screenshot.** That
   covers the channel token, the Claude sign-in and WireGuard keys. Secrets go file to file
   (`scp`), are compared by hash, and are never printed. `state/` on the box is mode 700.
4. **Nothing is public.** The service has no DNS name, no Cloudflare route and no port forward. It
   listens only on the box's LAN address, which is reached through WireGuard.
5. **Privileged commands are the owner's** (`sudo`, the gateway). Here there is exactly one, A1.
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

**D2. The phone reaches the box through WireGuard, not the internet.** The phone becomes a peer
of the same gateway, in split-tunnel mode: only the box's address goes through the tunnel, and
everything else uses the phone's normal connection. Android's always-on VPN keeps the tunnel up
on Wi-Fi and on mobile data. The app connects to `10.0.0.141:18790` exactly as it connects to the
laptop today. Nothing changes in the app or the server, and there is no TLS to manage and no
public port.
A public HTTPS address was considered and not chosen. The app speaks only `http`/`ws`, and it
would put on the internet a door to a Claude Code session, guarded by one token.
The laptop already reaches the box through its `nox` connection.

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

**D4. One container, one folder.** The image holds Bun 1.4.5, Claude Code 2.1.323 (both pinned
in the `Dockerfile`), tmux, the channel and its packages. The folder holds the release, the box's
settings and all state.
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

**D9. Listening only on the box's LAN address.** The port is published as
`10.0.0.141:18790` (`NOXIVISION_BIND` in `.env`), never on every interface. Docker's own rules go
around the host's firewall, so the bind address is what limits who can connect: WireGuard peers
and machines on the server's LAN. Not the internet, as long as the gateway forwards nothing to
that port (to confirm, §10). The channel token guards every message.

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
the copy identical, writes the new box's address and user ids into `.env`, and starts it there.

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
  .env                  this box's settings: address, port, user ids, cleanup, daily restart. Not secret
  release/              what the last push sent: Dockerfile, bin/, claude/, channel/, tmux.conf, RELEASE
  release.previous/     the push before, for rollback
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

**C. The phone**

6. **The phone's WireGuard peer** (D2), issued on the gateway by whoever runs it. Use split
   tunnel: `AllowedIPs = 10.0.0.141/32`, or the server's LAN, which would also cover a new VM on
   that LAN. Set it as Android's always-on VPN.
7. **The app:** Settings → Server → host `10.0.0.141`, port 18790, token unchanged. Test, then
   Connect.
8. **The real test, away from home:** Wi-Fi off, on mobile data. Ask "Hey Claude, what do you
   see?" with the glasses, then "Take me to …", and check that Maps starts.

**D. Afterwards**

9. The laptop's channel is no longer needed day to day. It can still run; the phone talks to
   whichever host the app names.
10. Record the steps in §11 and update the project's memory.

**Rolling back:** in the app, set the host back to the laptop's address, and start Claude Code
with the channel on the laptop, as before. `noxivision.sh stop` stops the box's service.

## 7. Moving to the new VM

**What the new VM needs:**

- Docker Engine with the Compose plugin.
- A user in the `docker` group, with the agent's SSH key.
- `/srv/noxivision` made once by root. The script prints the exact command if it is missing.
- Reachable from the laptop through WireGuard.
- Internet access out to Docker Hub, `claude.ai` and `downloads.claude.ai`, the npm registry, and
  the Anthropic API.

**The move**, from the laptop:

```sh
ClaudeVision/deploy/noxivision.sh move <user@new-vm> [address the phone will use]
```

1. Stops the service on the old box. It is stopped, not deleted.
2. Copies `/srv/noxivision` box to box through the laptop (over SSH, nothing stored on the
   laptop).
3. Compares every file by hash on both sides and stops if any differs. Only file names are shown.
4. Writes the new box's address and user ids into `.env`.
5. Builds and starts there, then checks `/health` from the laptop.

The sign-in, token, conversations and inbox all arrive with the folder, so there is no new sign-in
and no new token.

**After it:**

- In the app, change the host.
- On the phone's WireGuard, `AllowedIPs` must include the new address.
- In `noxivision.sh`, change the default `NOXIVISION_SSH` and commit.
- The old box keeps its folder, stopped. Remove it after 14 days, and only with the owner's yes:
  `cd /srv/noxivision && docker compose down`, then the owner removes the folder.

**If the move goes wrong:** `noxivision.sh start` on the old box (`NOXIVISION_SSH=<old>`), and
the app's host back.

## 8. Day to day

| | |
| --- | --- |
| Is it up? | `noxivision.sh status`: container, release, state size, `/health` from the laptop, last log lines |
| What happened? | `noxivision.sh logs [lines]`: the supervisor's log (sessions, restarts, cleanup); never the token |
| See Claude work | `noxivision.sh attach`, leave with Ctrl-b d |
| Ship a channel change | commit, then `noxivision.sh push` |
| Undo the last push | `noxivision.sh rollback` |
| Talk to it from the laptop | `noxivision.sh ask "text"` |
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

## 10. Open questions for the owner

1. **D10:** may the supervisor answer the development-channels warning for `server:noxivision`
   on each start?
2. **The phone's WireGuard peer:** who issues it, you or your friend? Should it allow only
   `10.0.0.141/32`, or the server's LAN?
3. **Port 18790 through WireGuard:** from the laptop, `10.0.0.141:22` answers and `10.0.0.141:18790`
   times out, while the box reaches its own `10.0.0.141:18790` (200). Either the friend's gateway
   passes only some ports from WireGuard peers to the box, or the box filters them. Whoever owns
   that rule allows TCP 18790 from the laptop's and the phone's WireGuard addresses. And from the
   internet: nothing should reach 18790.
4. **A fresh session every day** (`RESTART_DAILY_AT`), or one session until a restart?
5. **The host:** does the server's owner need to know about a new service on the box?
6. **The new VM**, when it is ready: its SSH login, and whether it is on the same LAN.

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
