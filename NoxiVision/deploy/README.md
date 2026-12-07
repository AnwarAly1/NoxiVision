# Deploy

Runs Claude Code and the channel server on an always-on Linux machine, in Docker, reachable from
the phone anywhere through a Cloudflare Tunnel.

```bash
cp deploy/local.env.example deploy/local.env   # your machine and hostname; git-ignored
deploy/noxivision.sh help
```

| File | What it is |
| --- | --- |
| `noxivision.sh` | Set up the machine, push a release, status and logs, attach to the Claude session, set up the tunnel, roll back, move to another machine |
| `cloudflare-tunnel.py` | Creates the tunnel and its DNS record through Cloudflare's API |
| `box/` | What runs on the machine: Dockerfile, compose file, Caddy gate, supervisor |

Documentation: [docs/hosting.md](../docs/hosting.md).
