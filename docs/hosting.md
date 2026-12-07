# Hosting: Claude on an always-on box

By default the channel server runs inside Claude Code on your computer, so the phone can talk to
Claude only while that computer is awake and on the same Wi-Fi. `deploy/` runs the same thing on an
always-on Linux box (a home server or a VM), reachable from anywhere at an HTTPS address:

```
Phone (Wi-Fi or mobile data)
   │ https://noxivision.example.com
   ▼
Cloudflare Tunnel ──► gate (Caddy: only the app's paths) ──► channel server ──► Claude Code
                         all three in one Docker Compose project, in /srv/noxivision on the box
```

- **No open port.** The box opens the tunnel outward; nothing listens on the internet.
- **The gate** passes only the paths the app uses (`/health`, `/ws`, `/upload`, `/message`,
  `/activity`) and answers 404 to everything else, including the dashboard and `/token`.
- **Claude on the box acts only with your yes.** It runs with Read as its only built-in tool.
  Managed settings allow the channel's tools and reading the phone's pictures, and deny shell,
  edit and web tools. Anything else, such as sending an email from your Gmail connector, is asked
  on your phone, by voice and on screen, before it runs.
- **Only your phones.** Besides the token, every request must be signed by a phone the box has
  paired, with a key kept in the phone's secure hardware. If the token leaked, it would not be
  enough.
- **One folder** holds the whole service, so moving it to another box is one command.

## What you need

- A Linux box with Docker Engine and Docker Compose v2, reachable from your computer over SSH
  with a key, as a user in the `docker` group.
- A Claude subscription or account to sign Claude Code in on the box.
- A domain on [Cloudflare](https://www.cloudflare.com/) for the tunnel (free plan is enough).
- On your computer: this repository, Bash, Python 3 and SSH.

## Configure

```bash
cp deploy/local.env.example deploy/local.env    # git-ignored
```

```bash
# deploy/local.env
NOXIVISION_SSH=you@your-box            # the box, over SSH
NOXIVISION_NAME=noxivision.example.com # the public name for the tunnel
```

## Install

1. **On the box, once, as root:** make the folder and give it to your SSH user.

   ```bash
   sudo install -d -o you -g you -m 750 /srv/noxivision
   ```

2. **From your computer:** send the release, write the box's settings, build and start.

   ```bash
   deploy/noxivision.sh setup
   ```

   It sends the **committed** `channel/` and `deploy/box/` (a `git archive`), so commit first.

3. **Sign Claude in:** attach to the session, sign in with your Claude account, trust the folder
   when asked, then leave with **Ctrl-b d** (don't exit Claude).

   ```bash
   deploy/noxivision.sh attach
   ```

   A supervisor answers Claude Code's development-channels warning on each start, but only when
   it names `server:noxivision`. Anything else waits for you.

4. **Give the box your channel token,** so the app's token stays the same. This copies the token
   file from your computer, without printing it:

   ```bash
   deploy/noxivision.sh copy-token
   ```

5. **Check:** a message to Claude on the box, and its reply.

   ```bash
   deploy/noxivision.sh ask
   ```

## The tunnel

Either way, the tunnel's token ends up on the box without being shown.

- **With a Cloudflare API token** (Account: Cloudflare Tunnel Edit, Zone: DNS Edit):

  ```bash
  deploy/noxivision.sh create-tunnel
  ```

  Paste the API token when asked. It creates the tunnel `noxivision`, routes your public name to
  the gate, adds the DNS record and installs the tunnel's token on the box.

- **In the Cloudflare dashboard:** Zero Trust → Networks → Tunnels → create a Cloudflared tunnel.
  Copy the install command (don't run it). Add a public hostname with service type **HTTP** and URL
  **`gate:8080`**. Then:

  ```bash
  deploy/noxivision.sh set-tunnel-token
  ```

  and paste the command, or the token alone.

## Connect the phone

In the app, Settings → Server: address `https://noxivision.example.com` (HTTPS turns on and the
port becomes 443), and the same token. Test connection, then Connect. It works on mobile data too.

The first phone to connect is paired with the box. For another phone (or the same one after the
app was deleted), open pairing first, then press Connect on that phone within the time given:

```bash
deploy/noxivision.sh pair          # 10 minutes; or: pair 30
deploy/noxivision.sh devices       # the paired phones: id, name, when paired, last seen
deploy/noxivision.sh unpair 3f9a1c # forget one, by the start of its id (or: unpair all)
```

A phone that is not paired shows "This phone isn't paired" and keeps retrying, so it connects by
itself once pairing is open. Settings → Assistant on the phone shows the first 8 digits of its id.

## Email and calendar

Claude on the box uses the connectors of the Claude account it signed in with. Connect Gmail and
Google Calendar at [claude.ai/settings/connectors](https://claude.ai/settings/connectors) with
that account, then `deploy/noxivision.sh restart` so the session loads them. Each tool is asked
on the phone before it runs. For a tool that only reads (searching mail, listing events), answer
"always" and it stops asking; sending an email or creating an invite asks every time, showing
what would go out.

Server voice doesn't go through the gate, so the phone reads replies with its own voice (or
ElevenLabs, with a key in the app).

## Day to day

| | |
| --- | --- |
| Is it up? | `deploy/noxivision.sh status` |
| Logs | `deploy/noxivision.sh logs [lines] [noxivision\|gate\|cloudflared]` |
| Watch Claude work | `deploy/noxivision.sh attach` (leave with Ctrl-b d) |
| Pair a new phone | `deploy/noxivision.sh pair [minutes]`, then Connect on the phone |
| Paired phones | `deploy/noxivision.sh devices`; forget one with `unpair <id\|all>` |
| Ship a change to the channel | commit, then `deploy/noxivision.sh push` |
| Undo the last push | `deploy/noxivision.sh rollback` |
| Restart, stop, start | `deploy/noxivision.sh restart`, `stop`, `start` |
| A fresh Claude session every day | set `RESTART_DAILY_AT=04:00` (UTC) in `/srv/noxivision/.env` on the box, then `restart` |
| Move to another box | `deploy/noxivision.sh move user@new-box`. It copies the folder, compares every file, starts the new box and stops the old one |

## On the box

```text
/srv/noxivision/
  compose.yaml           from the last push
  .env                   this box's settings (not secret): port, user ids, cleanup, tunnel
  release/               what the last push sent; release.previous/ is the one before
  state/claude/          SECRET (mode 700): Claude Code's sign-in, settings, conversations,
                         the channel token, the paired phones, the phone's pictures (deleted
                         after 7 days)
  state/cloudflared/     SECRET: the tunnel's token
```

The files that build it are in `deploy/box/`: the `Dockerfile`, `compose.yaml`, the gate's
`Caddyfile`, Claude Code's managed settings, and the supervisor.
