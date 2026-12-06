# Hosting Noxi Vision's server on a VM

Today the server side runs on the laptop: Claude Code, started with the Noxi Vision channel, is
the Claude that answers, and the phone reaches it over the home Wi-Fi. Once the laptop sleeps or
the phone leaves home, the app has nobody to talk to. This is the plan for moving the server side
to a VM on the main server (the one that runs NoxForge's production box), reachable from anywhere
through the same WireGuard gateway, so the laptop can be off.

Status: **plan, waiting for the VM.** Nothing has been installed yet. The open questions are in
§7; the decisions in §3 are proposed and need the owner's yes.

---

## 1. Rules

1. **The servers' code does not change** (standing rule of this project). Anything the VM needs
   is done around them: environment, a shim, the service. A change that turns out to be
   unavoidable is proposed to the owner first.
2. **No secret in the repository, a commit, a log, a chat message or a screenshot**: the channel
   token, the Claude login, WireGuard keys. Secrets go file to file (`scp`) and are compared by
   hash, never printed.
3. **Nothing is public.** The VM gets no port forward, no DNS record and no Cloudflare route. It
   is reached only through WireGuard.
4. **Privileged commands are the owner's** (`sudo`, `systemctl` as root, `wg-quick`, the
   gateway). The agent gives them one at a time and waits for the output. The owner's laptop shell
   is fish: no heredocs, `printf` instead. On the VM, commands are bash.
5. **The laptop stays the fallback** until the VM has passed every check in §5. Going back is
   changing one field in the app.
6. **Verify, don't assume.** Each step ends with a check. If one fails, stop and say what failed.

## 2. What runs today

| Piece | Today |
| --- | --- |
| The phone | Noxi Vision (`com.noxideus.noxivision`), Settings → Server: the laptop's LAN address, port 18790, the channel token, mode Auto |
| The server | `ClaudeVision/channel/server.ts` (Bun), started by Claude Code as the `noxivision` MCP server (`.mcp.json` at the repo root). It listens on `0.0.0.0:18790` for the phone and passes each message to Claude Code over MCP |
| Claude | The owner's Claude Code session, started with `claude --dangerously-load-development-channels "server:noxivision"`, on the owner's subscription. It reads the picture from the inbox and answers with the `reply` tool |
| State | `~/.claude/channels/visionclaude/` on the laptop (the older folder name, which the server still uses when it exists): `.channel-token`, `inbox/` (the pictures), `outbox/`, an optional `.env` for a server-side ElevenLabs key (not used: the phone speaks with Kokoro) |
| Gateway | `ClaudeVision/server/` is not used. It calls the Anthropic API with an API key, billed per use |
| Known quirk | The server runs `open http://localhost:18790` at startup and crashes on Linux when `open` is missing (PROTOCOL.md §6 Q5). A shim on `PATH` avoids it without touching the server |
| Code | The channel was changed on the local `android-port` branch (the Noxi Vision rename). `origin` is upstream's repository, which has none of this, so the VM cannot `git clone` it |

## 3. Decisions (proposed)

**D1. Move the channel, not the Gateway.** The channel is what the app uses every day, and its
answers come from Claude Code on the owner's subscription. The Gateway would need an Anthropic API
key, billed per message, and has never run against the real Claude. It can be added to the same VM
later; the app's Auto mode finds whichever answers.

So **Claude Code itself runs on the VM, all the time**: signed in once with the owner's account
(D5), kept alive by systemd (D4).

**D2. The phone reaches the VM through WireGuard, not the internet.** The phone gets its own
WireGuard peer on the gateway, used in split-tunnel mode: only the VM's address goes through the
tunnel (`AllowedIPs = <vm-ip>/32`), everything else stays on the phone's normal connection. Set as
Android's always-on VPN, it is there on Wi-Fi and on mobile data alike. The app then connects to
`<vm-ip>:18790` exactly as it connects to the laptop today: **no change to the app, no change to
the server, no TLS to manage, no open port.**

*Considered and not chosen:* a public HTTPS address behind Cloudflare, as NoxForge has. The app
speaks only `http`/`ws` today (`EndpointUrls`), so it would need TLS support first. More
importantly, it would put on the internet a door to a Claude Code session, guarded by one token.

*Costs:* Android runs one VPN at a time, so another VPN app on the phone would conflict. The
phone's peer has to be issued by whoever runs the gateway.

**D3. The VM's Claude can answer the phone and do nothing else.** It runs with
`--tools Read` (no shell, no file edits, no web access), `--permission-mode dontAsk` (anything not
allowed in advance is refused, never asked), and only `mcp__noxivision__reply`,
`mcp__noxivision__edit_message` and reading the inbox allowed. It runs as an unprivileged user
with no `sudo`, in an empty working folder. Two reasons:

- **Nobody is there to answer a permission prompt.** On the laptop the owner sees and approves
  them; on the VM a prompt would hang the session until someone attached to it.
- **A leaked token would not be a shell.** With the full tool set, whoever has the token could ask
  the session to run commands on the VM. Locked down, the most they could do is talk to Claude.

**D4. Kept alive by systemd, in tmux.** Claude Code needs a terminal, so a service for the
`noxivision` user starts it in a detached tmux session (`tmux new-session -d -s noxivision …`).
It starts at boot (lingering enabled for that user) and restarts if Claude Code exits. The
owner can watch it live over SSH with `tmux attach -t noxivision`.
Optional: a restart every night at 04:00. Every picture stays in the session's context until it
is compacted, so a fresh session each day stays fast and lighter on the subscription's limits.
The cost is that Claude forgets the previous day's conversation.

**D5. Signed in once, with the owner's subscription.** On the VM, `claude` then `/login`: it
prints a link, which the owner opens on the laptop and pastes the code back. The alternative is
`claude setup-token` (a long-lived token in a root-only file the service reads). Either way the
credentials stay on the VM and are never committed.
The VM's session shares the subscription's usage limits with anything the owner runs on the
laptop at the same time.

**D6. The same channel token.** The laptop's `.channel-token` is copied to the VM file to file,
so the only thing that changes in the app is the host. A fresh token on the VM would work as
well, typed into the app once.

**D7. Deploying the channel: an archive over SSH.** The VM receives `ClaudeVision/channel` as a
`git archive` of the local branch, unpacked to `/opt/noxivision/channel`. This is how NoxForge's
box gets `/srv/noxforge`. A small script beside this file (written in step B) does it and restarts the service. The
server rarely changes, so there is no CI and no timer.

**D8. The `open` shim.** `/opt/noxivision/bin/open` does nothing and exits 0. It is first on
the service's `PATH`, so the server's startup call succeeds instead of crashing.

**D9. A firewall that only lets WireGuard in.** On the VM (nftables, as on the Oasix VM): inbound
only SSH (22) and the channel (18790), and only from the WireGuard side. Outbound: Anthropic (the
Claude API and the login), the Bun and Claude Code installers, the npm registry (for the channel's `bun install`), and the OS's own updates. Whether
the VM may reach the rest of the server's network is the owner's (or the host's) call.

## 4. The VM

- **Debian 13 or Ubuntu 24.04 LTS** (not a rolling release; the same choice as for Oasix).
- **2 vCPU, 4 GB RAM, 20 GB disk.** Claude Code takes about 0.5 GB and Bun about 0.1 GB; the
  rest is headroom. A picture is about 100 KB: 1,000 messages are 100 MB, and a daily timer deletes
  inbox pictures older than 7 days.
- **No public address, no port forward.** A fixed address on the server's internal network that
  the gateway routes to WireGuard peers.
- **Two users:** the owner's admin user (SSH by key, `sudo`), and `noxivision` (no `sudo`, no
  login shell from outside), which runs Bun and Claude Code.

## 5. Steps

**A. Prepare (owner, with the agent)**

1. The VM exists, with the OS above, the admin user, and SSH by key.
2. WireGuard: the laptop's tunnel reaches the VM (`ping <vm-ip>`, `ssh admin@<vm-ip>`).
   *Stop if not:* the gateway or the laptop's `AllowedIPs` must include the VM first.
3. Base packages: `curl`, `unzip`, `tmux`, `nftables`, `unattended-upgrades`. Then the firewall
   (D9), checked from the laptop: 22 and 18790 answer over WireGuard; nothing else does.

**B. Install (agent, over SSH; root steps by the owner)**

4. The `noxivision` user, `/opt/noxivision/{channel,bin,work}`, the `open` shim.
5. Bun and Claude Code, installed for `noxivision` (their official installers).
6. The channel (D7), its `bun install`, and `/opt/noxivision/work/.mcp.json` pointing at it.
7. The Claude session's settings (D3) and the service (D4). Lingering enabled.
8. Sign in (D5): the owner attaches to tmux once and does `/login`.
9. The token (D6), copied file to file, compared by hash.
10. Start. Check from the laptop: `curl http://<vm-ip>:18790/health` answers. A test message with
    the token reaches the session, and the session answers it.
    *Stop if:* the session asks anything on screen (a permission, a trust prompt): fix the
    settings before going further.

**C. The phone**

11. The phone's WireGuard peer (D2): the WireGuard app, the config imported (file or QR), split
    tunnel to the VM only, always-on.
12. The app: Settings → Server → host `<vm-ip>`, Test, Connect.
13. **The real test, away from home:** Wi-Fi off, on mobile data. "Hey Claude, what do you see?"
    with the glasses; then "Take me to …" and check that Maps starts.

**D. Afterwards**

14. The laptop's channel is no longer needed day to day. Leave it as it is for the fallback, but
    don't run both at once: the phone talks to whichever host the app names.
15. The inbox cleanup timer (§4).
16. A dated note of what was done in this file's §8, and the project's memory updated.

**Rolling back:** in the app, set the host back to the laptop's address and start Claude Code
with the channel on the laptop, as before. Nothing on the phone depends on the VM.

## 6. What changes for the owner

- The app works anywhere the phone has a connection, with the laptop off.
- The phone shows WireGuard's key icon while it is connected.
- Answers come from the VM's Claude session. It doesn't share the laptop session's memory, and it
  can't do anything on the VM besides answering.
- Watching it work: `ssh` to the VM, then `tmux attach -t noxivision` (detach with Ctrl-b d).

## 7. Open questions for the owner

1. **The VM:** its address, its OS, the admin user's name, and whether the agent's SSH key
   should go on it (or a password once, replaced by a key).
2. **WireGuard for the laptop:** does the `nox` connection already route the VM's address? For
   NoxForge it covers `10.0.0.141`; a `/32` would need the new address added, on the laptop and on
   the gateway.
3. **WireGuard for the phone:** who issues a new peer on the gateway: the owner, or the friend who
   runs it? Is a second always-on VPN on the phone a problem?
4. **D1 and D2:** the channel on the owner's subscription (not the Gateway with an API key), and
   the phone through WireGuard (not a public address). Yes?
5. **D4:** the nightly fresh session, or one session that runs until it is restarted?
6. **The host's rules:** does the server's owner need to approve a new VM or new peers, as with
   "no VPN software on his network" for NoxForge?

## 8. Log

- 2026-12-06: plan written. Nothing installed.
