# Gateway server

`server/` is a standalone alternative to the [channel server](channel-server.md). It doesn't need
Claude Code: it calls the Claude API itself with your API key, runs your MCP servers, and loads
skills from `SKILL.md` files. Use it when Claude Code isn't running, or for a server that answers
on its own.

| | Channel server | Gateway |
| --- | --- | --- |
| Claude | Your Claude Code session | The Claude API, billed per use |
| Tools | Everything in that session | MCP servers from a config file |
| Voice | Optional server audio (ElevenLabs) | The phone reads replies |
| Protocol | WebSocket | HTTP (`POST /chat`) |

The app's **Auto** server type finds out which one it is talking to.

## Run it

Node.js 20 or later.

```bash
cd server
cp .env.example .env          # then set ANTHROPIC_API_KEY
npm install
npm run build
npm start
```

For development, `npm run dev` restarts on every change.

## Settings (`server/.env`)

| Setting | Default | What it does |
| --- | --- | --- |
| `ANTHROPIC_API_KEY` | required | Your Claude API key (from the [Claude Console](https://console.anthropic.com/)) |
| `PORT` | `18790` | The port it listens on |
| `CLAUDE_MODEL` | `claude-opus-5-5` | The model that answers |
| `GATEWAY_API_KEY` | none | If set, every endpoint but `/health` needs it in the `X-Gateway-Key` header. Enter the same value in the app (Settings → Server → Gateway key) |
| `MCP_CONFIG_PATH` | Claude Desktop's config | A JSON file listing MCP servers |
| `SKILL_PATHS` | none | More folders to search for `SKILL.md` files, separated by `:` |

`.env` is git-ignored. Never commit it.

Set `GATEWAY_API_KEY` whenever the Gateway can be reached by anyone but you: without it, anyone
who reaches the port can use your API key.

## MCP servers

The Gateway reads the `mcpServers` of the first of these files that exists:

1. `MCP_CONFIG_PATH`,
2. `~/Library/Application Support/Claude/claude_desktop_config.json` (Claude Desktop, macOS),
3. `~/.config/Claude/claude_desktop_config.json` (Linux).

Local servers (a command) and remote ones (a URL) both work:

```json
{
  "mcpServers": {
    "filesystem": {
      "command": "npx",
      "args": ["-y", "@modelcontextprotocol/server-filesystem", "/home/you/Documents"]
    },
    "my-remote-tools": {
      "url": "https://example.com/mcp",
      "headers": { "Authorization": "Bearer <token>" }
    }
  }
}
```

Restart the Gateway after a change.

## Skills

Each `SKILL.md` found is summarized in the system prompt, so Claude knows when to use it. The
Gateway looks in `server/skills/`, `~/.claude/skills/`, Claude Code's installed official plugins,
`~/.claude/scheduled-tasks/`, and the folders in `SKILL_PATHS`. `POST /skills/reload` reads them
again without a restart.

A skill file:

```markdown
---
description: Read a business card and save the contact
trigger: business card
---
Instructions for Claude…
```

## Endpoints

| Endpoint | What |
| --- | --- |
| `GET /health` | Always public. Status, MCP servers, tool count, skills, conversations |
| `POST /chat` | `{"text", "images": [base64 JPEG], "conversation_id"}` → `{"text", "tool_calls", "conversation_id"}` |
| `GET /tools` | The tools from your MCP servers (the app uses it to check the Gateway key) |
| `GET /tools/health` | Each MCP server's state |
| `GET /config`, `POST /config` | Read or change the model and `max_tokens` while it runs |
| `GET /skills`, `POST /skills/reload` | The loaded skills |

Each client may send 30 requests a minute; past that, the Gateway answers 429 with `retryAfter`, and
the app waits before sending again. Conversations are kept in memory until the Gateway restarts.

Try it without the app:

```bash
./test/test-chat.sh
```
