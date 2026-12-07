# Channel server

The bridge between the phone and a running Claude Code session. Bun, port 18790. Claude Code
starts it as the `noxivision` MCP server; the phone connects to it over WebSocket.

```bash
cd channel
bun install
claude --dangerously-load-development-channels "server:noxivision"   # from the repo root
```

It is also a Claude Code plugin (`.claude-plugin/plugin.json`, with a `configure` skill).

Documentation: [docs/channel-server.md](../docs/channel-server.md) (settings, dashboard, security,
endpoints) and [docs/getting-started.md](../docs/getting-started.md).
