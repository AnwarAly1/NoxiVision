#!/usr/bin/env bash
# ═══════════════════════════════════════════════════════════════════════
# Noxi Vision setup: checks the tools, sets up the channel server for
# Claude Code, and optionally the Gateway, the Android app and the iOS app.
#
#   ./setup.sh            interactive
#   ./setup.sh --help
#
# Runs on macOS and Linux (bash 3.2 or later). It never prints a secret:
# keys are read without echo and written to git-ignored files only.
# ═══════════════════════════════════════════════════════════════════════

set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
STATE_DIR="$HOME/.claude/channels/noxivision"
PORT=18790
OS="$(uname -s)"

# ── Colors (Graphite) ───────────────────────────────────────────────────
if [ -t 1 ]; then
    ACCENT='\033[38;2;210;218;229m'
    ACCENT_DIM='\033[38;2;172;173;175m'
    ACCENT_TEXT='\033[38;2;194;207;224m'
    INK='\033[38;2;233;233;235m'
    WHITE='\033[1;37m'
    GRAY='\033[0;90m'
    GREEN='\033[0;32m'
    RED='\033[0;31m'
    YELLOW='\033[1;33m'
    CYAN='\033[0;36m'
    DIM='\033[2m'
    RESET='\033[0m'
else
    ACCENT='' ACCENT_DIM='' ACCENT_TEXT='' INK='' WHITE='' GRAY='' GREEN='' RED='' YELLOW='' CYAN='' DIM='' RESET=''
fi

step() {
    printf '\n%b%s%b\n' "$ACCENT" "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━" "$RESET"
    printf '%b  %s%b\n' "$WHITE" "$1" "$RESET"
    printf '%b%s%b\n' "$ACCENT" "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━" "$RESET"
}
ok()   { printf '  %b✓%b %b\n' "$GREEN" "$RESET" "$1"; }
fail() { printf '  %b✗%b %b\n' "$RED" "$RESET" "$1"; }
warn() { printf '  %b!%b %b\n' "$YELLOW" "$RESET" "$1"; }
info() { printf '  %b→%b %b\n' "$CYAN" "$RESET" "$1"; }
dim()  { printf '  %b%b%b\n' "$DIM" "$1" "$RESET"; }
have() { command -v "$1" >/dev/null 2>&1; }

# Yes unless the answer starts with n. Without a terminal, the default.
confirm() {
    local answer default=${2:-y}
    if [ ! -t 0 ]; then [ "$default" = y ]; return; fi
    if [ "$default" = y ]; then
        printf '  %b▸%b %s %b[Y/n]%b ' "$ACCENT_TEXT" "$RESET" "$1" "$DIM" "$RESET"
    else
        printf '  %b▸%b %s %b[y/N]%b ' "$ACCENT_TEXT" "$RESET" "$1" "$DIM" "$RESET"
    fi
    read -r answer || answer=
    case "$answer" in
        [nN]*) return 1 ;;
        [yY]*) return 0 ;;
        *) [ "$default" = y ] ;;
    esac
}

# Reads a line into the variable named $1, with prompt $2.
ask() {
    local __value
    printf '  %b▸%b %s ' "$ACCENT_TEXT" "$RESET" "$2"
    read -r __value || __value=
    printf -v "$1" '%s' "$__value"
}

# Reads a secret into the variable named $1, without echo.
ask_secret() {
    local __value
    printf '  %b▸%b %s %b(nothing shows as you type)%b ' "$ACCENT_TEXT" "$RESET" "$2" "$DIM" "$RESET"
    read -rs __value || __value=
    echo
    printf -v "$1" '%s' "$__value"
}

# Sets KEY=value in the env file $1 (created owner-only), replacing an existing KEY line.
set_env_value() {
    local file=$1 key=$2 value=$3 tmp
    (umask 077 && touch "$file")
    tmp="$(mktemp "${file}.XXXXXX")"
    grep -v "^${key}=" "$file" >"$tmp" 2>/dev/null || true
    printf '%s=%s\n' "$key" "$value" >>"$tmp"
    chmod 600 "$tmp"
    mv "$tmp" "$file"
}

lan_ip() {
    local ip=""
    if [ "$OS" = Darwin ]; then
        ip="$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || true)"
    else
        ip="$(hostname -I 2>/dev/null | awk '{print $1}' || true)"
        [ -n "$ip" ] || ip="$(ip -4 route get 1.1.1.1 2>/dev/null | awk '{for (i = 1; i < NF; i++) if ($i == "src") print $(i + 1)}' || true)"
    fi
    printf '%s' "${ip:-your-computer-ip}"
}

usage() {
    sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'
}

logo() {
    echo
    printf '%b       ███╗   ██╗ ██████╗ ██╗  ██╗██╗%b\n' "$INK" "$RESET"
    printf '%b       ████╗  ██║██╔═══██╗╚██╗██╔╝██║%b\n' "$INK" "$RESET"
    printf '%b       ██╔██╗ ██║██║   ██║ ╚███╔╝ ██║%b\n' "$INK" "$RESET"
    printf '%b       ██║╚██╗██║██║   ██║ ██╔██╗ ██║%b\n' "$INK" "$RESET"
    printf '%b       ██║ ╚████║╚██████╔╝██╔╝ ██╗██║%b\n' "$INK" "$RESET"
    printf '%b       ╚═╝  ╚═══╝ ╚═════╝ ╚═╝  ╚═╝╚═╝%b\n' "$INK" "$RESET"
    printf '%b                 V I S I O N%b\n' "$ACCENT_DIM" "$RESET"
    echo
    printf '%b       Let Claude see the world through your eyes%b\n' "$WHITE" "$RESET"
    printf '%b       Built on VisionClaude by MR Dula Solutions (MIT)%b\n' "$DIM" "$RESET"
    printf '%b       github.com/mrdulasolutions/visionclaude%b\n' "$GRAY" "$RESET"
    echo
}

# ── 1. Tools ────────────────────────────────────────────────────────────
check_tools() {
    step "1. Tools"
    if have bun; then ok "Bun $(bun --version 2>/dev/null)"; else
        fail "Bun is missing: the channel server needs it"
        info "Install: ${CYAN}curl -fsSL https://bun.sh/install | bash${RESET}, then open a new terminal"
    fi
    if have claude; then ok "Claude Code"; else
        fail "Claude Code is missing"
        info "Install: ${CYAN}npm install -g @anthropic-ai/claude-code${RESET}, then run ${CYAN}claude${RESET} once to sign in"
    fi
    if have node; then ok "Node.js $(node --version) (for the Gateway)"; else
        dim "Node.js not found: only the Gateway needs it"
    fi
    if have java && java -version 2>&1 | grep -q 'version "21'; then ok "JDK 21 (for the Android app)"; else
        dim "JDK 21 not found on PATH: only building the Android app needs it (or set JAVA_HOME)"
    fi
    if [ "$OS" = Darwin ]; then
        if have xcodebuild; then ok "$(xcodebuild -version 2>/dev/null | head -n 1) (for the iOS app)"; else
            dim "Xcode not found: only building the iOS app needs it"
        fi
        if have xcodegen; then ok "XcodeGen"; else
            dim "XcodeGen not found: ${CYAN}brew install xcodegen${RESET} (iOS app only)"
        fi
    fi
}

# ── 2. Channel server ───────────────────────────────────────────────────
setup_channel() {
    step "2. Channel server (Claude Code)"
    if ! have bun; then
        warn "Skipped: install Bun first, then run ./setup.sh again"
        return
    fi
    (cd "$ROOT/channel" && bun install --no-summary >/dev/null) && ok "Channel dependencies installed"

    local server="$ROOT/channel/server.ts" mcp="$ROOT/.mcp.json"
    # Adds or updates the "noxivision" entry, keeping any other servers in the file.
    MCP_FILE="$mcp" SERVER_PATH="$server" bun -e '
        const fs = require("fs");
        const file = process.env.MCP_FILE;
        let config = {};
        try { config = JSON.parse(fs.readFileSync(file, "utf8")); } catch {}
        config.mcpServers = config.mcpServers ?? {};
        config.mcpServers.noxivision = { command: "bun", args: ["run", process.env.SERVER_PATH] };
        fs.writeFileSync(file, JSON.stringify(config, null, 2) + "\n");
    '
    ok ".mcp.json points Claude Code at ${DIM}channel/server.ts${RESET}"

    mkdir -p "$STATE_DIR"
    chmod 700 "$STATE_DIR" 2>/dev/null || true
    if [ -f "$STATE_DIR/.env" ] && grep -q '^ELEVENLABS_API_KEY=.' "$STATE_DIR/.env"; then
        ok "Server voice: an ElevenLabs key is already saved"
    elif confirm "Add an ElevenLabs key, so the server reads replies in a natural voice? (optional)" n; then
        local key
        ask_secret key "ElevenLabs API key:"
        if [ -n "$key" ]; then
            set_env_value "$STATE_DIR/.env" ELEVENLABS_API_KEY "$key"
            ok "Saved in ${DIM}~/.claude/channels/noxivision/.env${RESET}"
        fi
        key=
    else
        dim "No server voice: the phone reads replies (add a key later on the dashboard or in the app)"
    fi
}

# ── 3. Gateway (optional) ───────────────────────────────────────────────
setup_gateway() {
    step "3. Gateway (optional: the Claude API instead of Claude Code)"
    if ! confirm "Set up the Gateway?" n; then
        dim "Skipped. See docs/gateway-server.md to set it up later"
        return
    fi
    if ! have node || ! have npm; then
        warn "Skipped: the Gateway needs Node.js 20 or later"
        return
    fi
    local env="$ROOT/server/.env"
    if [ ! -f "$env" ]; then
        (umask 077 && cp "$ROOT/server/.env.example" "$env")
        ok "Created server/.env from .env.example"
    fi
    if grep -q '^ANTHROPIC_API_KEY=sk-ant-\.\.\.$' "$env" || ! grep -q '^ANTHROPIC_API_KEY=.' "$env"; then
        local key
        ask_secret key "Claude API key (from console.anthropic.com):"
        if [ -n "$key" ]; then set_env_value "$env" ANTHROPIC_API_KEY "$key"; ok "API key saved in server/.env"; fi
        key=
    else
        ok "An API key is already in server/.env"
    fi
    if ! grep -q '^GATEWAY_API_KEY=.' "$env" && confirm "Protect the Gateway with a key the app must send? (recommended)" y; then
        set_env_value "$env" GATEWAY_API_KEY "$(LC_ALL=C tr -dc 'a-f0-9' </dev/urandom | head -c 32)"
        ok "GATEWAY_API_KEY generated in server/.env: enter it in the app (Settings → Server → Gateway key)"
    fi
    (cd "$ROOT/server" && npm install --no-audit --no-fund >/dev/null && npm run build >/dev/null) \
        && ok "Gateway built: ${CYAN}cd server && npm start${RESET}" \
        || fail "The Gateway build failed: run ${CYAN}cd server && npm install && npm run build${RESET} to see why"
}

# ── 4. Android app (optional) ───────────────────────────────────────────
setup_android() {
    step "4. Android app (optional)"
    if ! confirm "Build the Android app now?" n; then
        dim "Skipped. See docs/android.md"
        return
    fi
    local props="$ROOT/android/local.properties" sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [ -z "$sdk" ]; then
        if [ -d "$HOME/Android/Sdk" ]; then sdk="$HOME/Android/Sdk"; elif [ -d "$HOME/Library/Android/sdk" ]; then sdk="$HOME/Library/Android/sdk"; fi
    fi
    if [ ! -f "$props" ] || ! grep -q '^sdk.dir=' "$props"; then
        if [ -z "$sdk" ]; then
            ask sdk "Path of your Android SDK:"
        fi
        if [ -z "$sdk" ] || [ ! -d "$sdk" ]; then
            fail "No Android SDK found: install Android Studio, or set ANDROID_HOME"
            return
        fi
        printf 'sdk.dir=%s\n' "$sdk" >>"$props"
        ok "android/local.properties points at the SDK"
    fi
    info "Building (the first build downloads Gradle, the SDK parts and ~330 MB of voice model)…"
    if (cd "$ROOT/android" && ./gradlew assembleDebug -q); then
        ok "APK: ${DIM}android/app/build/outputs/apk/debug/app-debug.apk${RESET}"
        if have adb && adb get-state >/dev/null 2>&1 && confirm "A phone is connected over USB. Install the app on it?" y; then
            (cd "$ROOT/android" && ./gradlew installDebug -q) && ok "Installed on the phone"
        fi
    else
        fail "The build failed: see the output above, and docs/android.md"
    fi
}

# ── 5. iOS app (optional, macOS) ────────────────────────────────────────
setup_ios() {
    [ "$OS" = Darwin ] || return 0
    step "5. iOS app (optional)"
    if ! confirm "Prepare the Xcode project now?" n; then
        dim "Skipped. See docs/ios.md"
        return
    fi
    if ! have xcodegen; then
        if have brew && confirm "Install XcodeGen with Homebrew?" y; then brew install xcodegen; else
            fail "XcodeGen is needed: ${CYAN}brew install xcodegen${RESET}"
            return
        fi
    fi
    local local_cfg="$ROOT/ios/Config/Local.xcconfig" team
    if [ ! -f "$local_cfg" ]; then
        cp "$ROOT/ios/Config/Local.example.xcconfig" "$local_cfg"
        ask team "Your Apple team ID (Xcode → Settings → Accounts; Enter to set it later in Xcode):"
        if [ -n "$team" ]; then
            sed -e "s/^DEVELOPMENT_TEAM = .*/DEVELOPMENT_TEAM = $team/" "$local_cfg" >"$local_cfg.tmp" && mv "$local_cfg.tmp" "$local_cfg"
        else
            sed -e 's/^DEVELOPMENT_TEAM = .*/DEVELOPMENT_TEAM =/' "$local_cfg" >"$local_cfg.tmp" && mv "$local_cfg.tmp" "$local_cfg"
        fi
        ok "ios/Config/Local.xcconfig created"
    fi
    (cd "$ROOT/ios" && xcodegen generate --quiet) && ok "Generated ios/NoxiVision.xcodeproj"
    if confirm "Open it in Xcode?" y; then open "$ROOT/ios/NoxiVision.xcodeproj"; fi
}

# ── Summary ─────────────────────────────────────────────────────────────
summary() {
    step "Ready"
    echo
    printf '  %bStart Claude Code with the channel, from this folder:%b\n\n' "$WHITE" "$RESET"
    printf '    %bcd "%s"%b\n' "$CYAN" "$ROOT" "$RESET"
    printf '    %bclaude --dangerously-load-development-channels "server:noxivision"%b\n\n' "$CYAN" "$RESET"
    printf '  %bThen, in the app → Settings → Server:%b\n\n' "$WHITE" "$RESET"
    printf '    Address   %b%s%b\n' "$ACCENT_TEXT" "$(lan_ip)" "$RESET"
    printf '    Port      %b%s%b\n' "$ACCENT_TEXT" "$PORT" "$RESET"
    printf '    Token     %bon the dashboard: http://localhost:%s%b\n\n' "$ACCENT_TEXT" "$PORT" "$RESET"
    dim "Docs: docs/getting-started.md · Problems: docs/troubleshooting.md"
    echo
}

main() {
    case "${1:-}" in
        -h|--help) usage; exit 0 ;;
        '') ;;
        *) usage; exit 1 ;;
    esac
    logo
    check_tools
    setup_channel
    setup_gateway
    setup_android
    setup_ios
    summary
}

main "$@"
