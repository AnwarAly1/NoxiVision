# Gateway server

A standalone Node.js server that answers the phone with the Claude API, with MCP tools and
skills. Use it when you don't want to keep a Claude Code session open. It needs an Anthropic API
key, billed per use.

```bash
cd server
cp .env.example .env      # set ANTHROPIC_API_KEY
npm install
npm run build
npm start                 # port 18790, like the channel server: run one or the other
```

Documentation: [docs/gateway-server.md](../docs/gateway-server.md) (settings, MCP servers, skills,
endpoints).
