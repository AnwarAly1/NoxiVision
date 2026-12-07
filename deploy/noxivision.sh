#!/usr/bin/env bash
# Noxi Vision's server side on a box, run from the laptop. See docs/hosting.md.
#
#   noxivision.sh setup [commit]        first time on a box: the folder's contents, .env, first push
#   noxivision.sh push [commit]         send the committed channel and deploy/box, rebuild, restart
#   noxivision.sh status                services, release, state size, health (through the tunnel once set), log
#   noxivision.sh logs [lines] [service]
#                                       a service's log: noxivision (the supervisor; default), gate, cloudflared
#   noxivision.sh attach                the Claude session (sign in there once); leave it with Ctrl-b d
#   noxivision.sh copy-token            the laptop's channel token to the box, file to file
#   noxivision.sh create-tunnel [name]  the owner pastes a Cloudflare API token; the tunnel, its route,
#                                       its DNS record and its token on the box (cloudflare-tunnel.py)
#   noxivision.sh set-tunnel-token [https://name]
#                                       or: the owner pastes a tunnel token from the dashboard
#   noxivision.sh ask ["text"]          a text message to Claude on the box, and its reply
#   noxivision.sh pair [minutes]        let a new phone pair with the box for a while (default 10)
#   noxivision.sh devices               the phones paired with the box
#   noxivision.sh unpair <id|all>       forget a paired phone (its id from `devices`), or all of them
#   noxivision.sh restart | stop | start
#   noxivision.sh rollback              back to the release before the last push
#   noxivision.sh move <user@box> [address]
#                                       everything to another box; the old one is stopped, not deleted
#
# Settings come from the environment or from deploy/local.env (git-ignored; copy
# local.env.example):
#   NOXIVISION_SSH    the box, as user@host (required)
#   NOXIVISION_NAME   the public name the tunnel answers at, e.g. noxivision.example.com
#                     (the default for create-tunnel and set-tunnel-token)
# The channel is reached at the box's NOXIVISION_URL (the tunnel) once that is set, and before that
# on the box itself, over SSH. It is a bash script, so it runs from other shells as it is.
set -euo pipefail

LOCAL_ENV="$(dirname "$0")/local.env"
# shellcheck source=/dev/null
[ -f "$LOCAL_ENV" ] && . "$LOCAL_ENV"
BOX=${NOXIVISION_SSH:-}
NAME=${NOXIVISION_NAME:-}
DIR=/srv/noxivision
ROOT=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
SSH_OPTS=(-o BatchMode=yes -o ConnectTimeout=10)
STAGE=
trap '[ -z "$STAGE" ] || rm -rf "$STAGE"' EXIT

die() { printf 'noxivision: %s\n' "$*" >&2; exit 1; }
case ${1:-} in
  ''|help|-h|--help) ;;
  *) [ -n "$BOX" ] || die "set NOXIVISION_SSH=user@host (or put it in deploy/local.env; see local.env.example)" ;;
esac
on() { local host=$1; shift; ssh "${SSH_OPTS[@]}" "$host" "$@"; }
box() { on "$BOX" "$@"; }
compose_on() { local host=$1; shift; on "$host" "cd $DIR && docker compose $*"; }
compose() { compose_on "$BOX" "$@"; }

# The folder must exist and belong to the SSH user; making it in /srv needs root, once.
need_folder() {
  local host=$1
  on "$host" true || die "cannot reach $host over SSH (is the box up, and your VPN if it needs one?)"
  on "$host" 'docker version >/dev/null 2>&1 && docker compose version >/dev/null 2>&1' \
    || die "$host: this user cannot run docker (it must be in the docker group)"
  if ! on "$host" "test -d $DIR && test -w $DIR"; then
    printf '%s needs the folder %s, made once as root. On that box, run:\n\n  sudo install -d -o %s -g %s -m 750 %s\n\nThen run this again.\n' \
      "$host" "$DIR" "$(on "$host" 'id -un')" "$(on "$host" 'id -gn')" "$DIR"
    exit 2
  fi
}

# A setting from the host's .env; empty when it is not there.
env_of() { on "$1" "sed -n 's/^$2=//p' $DIR/.env | tail -n 1"; }

# KEY=value in the host's .env, adding the line when an older .env lacks it. Values are checked
# by the callers (an address, a URL, a word), so they need no quoting here.
set_env() {
  local host=$1 key=$2 value=$3
  on "$host" "cd $DIR && if grep -q '^$key=' .env; then sed -i 's|^$key=.*|$key=$value|' .env; else printf '%s=%s\n' '$key' '$value' >>.env; fi"
}

# .env from the release's env.example, with the host's user ids, and the address the channel's
# port is published on: 127.0.0.1 (checks on the box only; the phone uses the tunnel), unless an
# address is given for a phone on the box's LAN (D9).
make_env() {
  local host=$1 bind=${2:-127.0.0.1}
  [[ $bind =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "not an IPv4 address: '$bind'"
  on "$host" "set -e; cd $DIR; umask 077; [ -f .env ] || cp release/env.example .env; u=\$(id -u); g=\$(id -g);
    sed -i -e 's/^NOXIVISION_BIND=.*/NOXIVISION_BIND=$bind/' -e \"s/^NOXIVISION_UID=.*/NOXIVISION_UID=\$u/\" -e \"s/^NOXIVISION_GID=.*/NOXIVISION_GID=\$g/\" .env"
  echo ".env on $host: the channel's port on $bind; the services run as $(on "$host" 'echo "$(id -un) ($(id -u))"')"
}

# The committed channel and deploy/box, as /srv/noxivision/release; the one before is kept.
send_release() {
  local rev=${1:-HEAD} sha
  sha=$(git -C "$ROOT" rev-parse --short=12 "$rev^{commit}")
  if [ -n "$(git -C "$ROOT" status --porcelain -- channel deploy/box)" ]; then
    echo "note: channel or deploy/box has changes that are not committed; only commit $sha is sent"
  fi
  STAGE=$(mktemp -d)
  git -C "$ROOT" archive "$sha" channel deploy/box | tar -x -C "$STAGE"
  mkdir "$STAGE/release"
  cp -a "$STAGE/deploy/box/." "$STAGE/release/"
  cp -a "$STAGE/channel" "$STAGE/release/channel"
  printf '%s %s\n' "$sha" "$(date -u +%Y-%m-%dT%H:%MZ)" >"$STAGE/release/RELEASE"
  tar -C "$STAGE/release" -czf - . | box "set -e; cd $DIR; rm -rf release.incoming; mkdir release.incoming
    tar -xzf - -C release.incoming
    rm -rf release.previous; if [ -d release ]; then mv release release.previous; fi
    mv release.incoming release; cp release/compose.yaml compose.yaml"
  echo "sent $sha to $BOX:$DIR/release"
}

# Where to reach a host's channel. With NOXIVISION_URL in its .env (the tunnel): that address,
# from this laptop, the way the phone does. Without: the published port, on the box itself, since
# only SSH gets through to the box. Sets CH_URL or CH_BOX.
locate() {
  local host=$1 bind port
  CH_URL=$(env_of "$host" NOXIVISION_URL)
  CH_URL=${CH_URL%/}
  CH_BOX=
  if [ -z "$CH_URL" ]; then
    bind=$(env_of "$host" NOXIVISION_BIND)
    port=$(env_of "$host" NOXIVISION_PORT)
    CH_BOX=http://${bind:-127.0.0.1}:${port:-18790}
  fi
}
where() { if [ -n "$CH_URL" ]; then echo "$CH_URL (from this laptop, through the tunnel)"; else echo "$CH_BOX (on the box)"; fi; }

# curl to a path of the channel that locate found. More arguments go to curl, and so does stdin
# (the token header, with -K -), on the box too.
ch_curl() {
  local host=$1 path=$2 args=
  shift 2
  if [ -n "$CH_URL" ]; then
    curl -fsS -m 10 "$@" "$CH_URL$path"
  else
    # Quoted for the box's shell. With no arguments, printf would still give one empty ''.
    [ $# -eq 0 ] || args=$(printf '%q ' "$@")
    on "$host" "curl -fsS -m 10 $args$CH_BOX$path"
  fi
}

# Waits up to 2 minutes for /health.
ready_on() {
  local host=$1 i
  locate "$host"
  for i in $(seq 24); do
    if ch_curl "$host" /health -o /dev/null 2>/dev/null; then
      echo "the channel answers at $(where)"
      return 0
    fi
    sleep 5
  done
  echo "the channel is not answering at $(where) yet. Claude may need signing in, or a dialog is waiting: noxivision.sh attach"
  compose_on "$host" "logs --tail 12 --no-log-prefix noxivision"
  if [ -n "$CH_URL" ]; then
    echo "--- the tunnel, last lines"
    compose_on "$host" "logs --tail 6 --no-log-prefix cloudflared"
  fi
  return 1
}

cmd_setup() {
  need_folder "$BOX"
  box "umask 077 && mkdir -p $DIR/state/claude && chmod 700 $DIR/state $DIR/state/claude"
  send_release "${1:-HEAD}"
  if box "test -f $DIR/.env"; then echo "kept the box's .env"; else make_env "$BOX"; fi
  compose "up -d --build"
  ready_on "$BOX" || true
}

cmd_push() {
  box "test -f $DIR/.env && test -d $DIR/state/claude" || die "$BOX is not set up yet: noxivision.sh setup"
  send_release "${1:-HEAD}"
  compose "up -d --build"
  ready_on "$BOX"
}

cmd_status() {
  compose "ps -a --format 'table {{.Name}}\t{{.Status}}'"
  box "printf 'release: '; cat $DIR/release/RELEASE; printf 'state:   '; du -sh $DIR/state | cut -f1"
  locate "$BOX"
  printf 'health:  '
  ch_curl "$BOX" /health 2>/dev/null || printf 'no answer'
  printf '  at %s\n--- the supervisor, last lines\n' "$(where)"
  compose "logs --tail 10 --no-log-prefix noxivision"
}

# The laptop's channel token file, in the channel server's state folder.
token_file() {
  local f=$HOME/.claude/channels/noxivision/.channel-token
  [ -s "$f" ] || die "no channel token on this laptop ($f)"
  printf '%s\n' "$f"
}

cmd_copy_token() {
  local src dst=$DIR/state/claude/channels/noxivision/.channel-token a b
  src=$(token_file)
  box "umask 077 && mkdir -p $DIR/state/claude/channels/noxivision"
  scp -q "${SSH_OPTS[@]}" "$src" "$BOX:$dst"
  box "chmod 600 $dst"
  a=$(sha256sum <"$src" | cut -c1-64)
  b=$(box "sha256sum <$dst | cut -c1-64")
  [ "$a" = "$b" ] || die "the copy on the box differs from the laptop's token"
  echo "the box has the laptop's channel token (the same file, compared by hash; neither is shown)"
  compose "restart" >/dev/null
  echo "restarted, so the channel server reads it"
  ready_on "$BOX" || true
}

# The tunnel's token to the box's state/cloudflared/token, over SSH's stdin: never on a command
# line, a screen or this laptop's disk. Then .env turns the tunnel on, and it starts.
install_tunnel_token() {
  local tok=$1 url=$2 id a b
  id=$(printf '%s' "$tok" | python -I -B -c 'import base64, binascii, json, sys
s = sys.stdin.read().strip()
s += "=" * (-len(s) % 4)
try:
    d = json.loads(base64.b64decode(s, validate=True))
except (binascii.Error, ValueError):
    d = json.loads(base64.urlsafe_b64decode(s))
assert all(isinstance(d.get(k), str) and d[k] for k in ("a", "t", "s"))
print(d["t"])' 2>/dev/null) || die "that is not a tunnel token"
  printf '%s' "$tok" | box "set -e; cd $DIR; umask 077; mkdir -p state/cloudflared; chmod 700 state/cloudflared
    cat >state/cloudflared/token.new; mv state/cloudflared/token.new state/cloudflared/token"
  a=$(printf '%s' "$tok" | sha256sum | cut -c1-64)
  b=$(box "sha256sum <$DIR/state/cloudflared/token | cut -c1-64")
  [ "$a" = "$b" ] || die "the token on the box differs from the one given"
  echo "the box has the token of tunnel $id (compared by hash; not shown)"
  set_env "$BOX" COMPOSE_PROFILES tunnel
  set_env "$BOX" NOXIVISION_URL "$url"
  set_env "$BOX" NOXIVISION_BIND 127.0.0.1
  echo ".env: the tunnel is on; the phone uses $url; the channel's port is only on the box's 127.0.0.1"
  compose "up -d --build"
  ready_on "$BOX"
}

needs_tunnel_release() {
  box "test -f $DIR/.env && test -f $DIR/release/gate/Caddyfile" || die "$BOX does not have the tunnel's release yet: noxivision.sh push"
  [ -t 0 ] || die "run this in a terminal: it reads a token from the keyboard"
}

# The owner pastes the tunnel's token (or Cloudflare's install command holding it).
cmd_set_tunnel_token() {
  local url=${1:-${NAME:+https://$NAME}} line tok
  [[ $url =~ ^https://[a-z0-9.-]+$ ]] || die "usage: noxivision.sh set-tunnel-token [https://public-name]"
  needs_tunnel_release
  printf '%s\n' "Cloudflare shows the tunnel's token in an install command (it starts with eyJ)." \
    "Paste that command, or the token alone. Nothing shows as you paste; then press Enter."
  printf 'token: '
  IFS= read -rs line
  echo
  [[ $line =~ (eyJ[A-Za-z0-9+/_=-]{40,}) ]] || die "no tunnel token in what was pasted (it starts with eyJ)"
  tok=${BASH_REMATCH[1]}
  line=
  install_tunnel_token "$tok" "$url"
}

# For an owner whose dashboard cannot create tunnels: cloudflare-tunnel.py makes the tunnel, its
# route and its DNS record with an API token pasted at a hidden prompt, and hands the tunnel's
# token straight to install_tunnel_token.
cmd_create_tunnel() {
  local name=${1:-$NAME} tok
  [[ $name =~ ^[a-z0-9-]+(\.[a-z0-9-]+){2,}$ ]] || die "usage: noxivision.sh create-tunnel [public-name]"
  needs_tunnel_release
  tok=$(python -I -B "$(dirname "$0")/cloudflare-tunnel.py" "$name") || die "the tunnel is not set up (the reason is above)"
  install_tunnel_token "$tok" "https://$name"
}

# Sends a text message as the phone does (POST /message), then waits up to 90 s for Claude's reply
# in the channel's activity list. The token goes to curl on stdin: never on a command line or screen.
# The channel's own folder in the container (the token, the paired phones, the inbox).
CH_STATE=/home/noxivision/.claude/channels/noxivision

# Runs inside the container, where the channel needs only the token: the paired-phone check
# (DESIGN.md D16) is for requests from outside it. The token is read there and never shown.
in_channel() { box "docker exec -i noxivision sh -c '$1'"; }
channel_curl() {
  in_channel "curl -fsS -m 10 -H \"Authorization: Bearer \$(cat $CH_STATE/.channel-token)\" $1 http://127.0.0.1:18790$2"
}

cmd_ask() {
  local text=${1:-"A test from the laptop: please reply with one short sentence."} since body i reply
  since=$(date -u +%Y-%m-%dT%H:%M:%S)
  body=$(python -I -B -c 'import json, sys; print(json.dumps({"text": sys.argv[1]}))' "$text")
  printf '%s' "$body" | channel_curl "-H Content-Type:application/json --data-binary @-" /message >/dev/null \
    || die "the channel on $BOX did not take the message (noxivision.sh status)"
  echo "sent to the channel on $BOX; waiting for Claude's reply"
  for i in $(seq 30); do
    sleep 3
    reply=$(channel_curl "" /activity </dev/null | python -I -B -c 'import json, sys
since = sys.argv[1]
for e in json.load(sys.stdin)["activity"]:
    if e.get("direction") == "out" and e.get("source") == "claude" and e.get("ts", "") >= since:
        print(e.get("text", "")); break' "$since") || true
    if [ -n "$reply" ]; then echo "Claude: $reply"; return 0; fi
  done
  die "no reply in 90 s: noxivision.sh attach, to see the session"
}

cmd_pair() {
  local minutes=${1:-10}
  [[ $minutes =~ ^[0-9]+$ ]] && [ "$minutes" -ge 1 ] && [ "$minutes" -le 60 ] || die "pair takes a number of minutes, 1 to 60"
  in_channel "umask 077 && echo \$(( \$(date +%s) + $minutes * 60 )) > $CH_STATE/pairing-open-until" </dev/null \
    || die "could not open pairing on $BOX (noxivision.sh status)"
  echo "pairing is open for $minutes minute(s): on the new phone, Settings → Server → Connect"
}

cmd_devices() {
  in_channel "cat $CH_STATE/devices.json 2>/dev/null || echo '{}'" </dev/null | python -I -B -c 'import json, sys
devices = json.load(sys.stdin).get("devices", [])
if not devices:
    print("no phone is paired yet: the first one to connect will be")
for d in devices:
    i, n, a, l = (str(d.get(k) or "-") for k in ("id", "name", "added", "last_seen"))
    print(i, n.ljust(24), "paired", a[:16], " last seen", l[:16])'
}

cmd_unpair() {
  local which=${1:-} current updated
  [ -n "$which" ] || die "unpair takes a phone id from noxivision.sh devices, or all"
  current=$(in_channel "cat $CH_STATE/devices.json 2>/dev/null || echo '{}'" </dev/null)
  updated=$(printf '%s' "$current" | python -I -B -c 'import json, sys
which = sys.argv[1]
devices = json.load(sys.stdin).get("devices", [])
kept = [] if which == "all" else [d for d in devices if not d.get("id", "").startswith(which)]
if len(kept) == len(devices):
    sys.exit("no paired phone has the id " + which)
print(json.dumps({"devices": kept}, indent=2))' "$which") || exit 1
  printf '%s\n' "$updated" | in_channel "umask 077 && cat > $CH_STATE/devices.json" \
    || die "could not save the paired phones on $BOX"
  echo "forgotten. While some phone is still paired, a forgotten one pairs again only when pairing is open (noxivision.sh pair); with none left, the next phone to connect pairs"
}

cmd_rollback() {
  box "test -d $DIR/release.previous" || die "no earlier release on $BOX"
  box "set -e; cd $DIR; mv release release.rolledback; mv release.previous release
    mv release.rolledback release.previous; cp release/compose.yaml compose.yaml"
  echo "release now: $(box "cat $DIR/release/RELEASE")"
  compose "up -d --build"
  ready_on "$BOX"
}

cmd_move() {
  local new=${1:-} bind=${2:-} list a b
  [ -n "$new" ] || die "usage: noxivision.sh move <user@new-box> [address the phone will use]"
  need_folder "$new"
  on "$new" "test -z \"\$(ls -A $DIR)\"" || die "$new:$DIR is not empty; nothing was changed"
  box "test -d $DIR/state/claude" || die "nothing to move on $BOX"

  echo "1/5 stopping the service on $BOX (stopped, not deleted; its tunnel too, so only one box answers)"
  compose "stop"
  echo "2/5 copying $DIR from $BOX to $new"
  box "tar -C $DIR -czf - --exclude=./release.previous ." | on "$new" "tar -C $DIR -xzf -"
  echo "3/5 comparing every file on both boxes"
  list='find . -path ./release.previous -prune -o -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum'
  a=$(box "cd $DIR && $list")
  b=$(on "$new" "cd $DIR && $list")
  if [ "$a" != "$b" ]; then
    echo "these files differ (hashes not shown):"
    diff <(printf '%s\n' "$a") <(printf '%s\n' "$b") | sed -n 's/^[<>] [0-9a-f]\{64\}  //p' | sort -u
    die "the copy is not the same. $BOX is stopped: noxivision.sh start brings it back"
  fi
  echo "    $(printf '%s\n' "$a" | wc -l) files, identical"
  echo "4/5 the new box's settings"
  make_env "$new" "$bind"
  echo "5/5 building and starting on $new"
  compose_on "$new" "up -d --build"
  if ! ready_on "$new"; then
    echo "The old box is still stopped, with its tunnel still on in its .env. To go back:"
    echo "  NOXIVISION_SSH=$new noxivision.sh stop, then noxivision.sh start"
    exit 1
  fi
  if [ -n "$CH_URL" ]; then
    # Two connectors on one tunnel share the requests: a later `start` on the old box must not
    # bring its tunnel back. Its token stays in its folder, unused.
    set_env "$BOX" COMPOSE_PROFILES ''
    echo "the old box's tunnel is off in its .env, so starting it can never split the phone's requests"
  fi
  cat <<EOF

Moved. Next:
  - from now on: NOXIVISION_SSH=$new noxivision.sh status (and change it in deploy/local.env)
  - the app: nothing to change when it uses the tunnel's address. Otherwise, the new address.
  - $BOX keeps everything, stopped. Remove it only after 14 days, and only with the owner's yes.
EOF
}

case ${1:-} in
  setup) shift; cmd_setup "$@" ;;
  push) shift; cmd_push "$@" ;;
  status) cmd_status ;;
  logs) compose "logs --tail ${2:-50} --no-log-prefix ${3:-noxivision}" ;;
  attach) ssh -t "${SSH_OPTS[@]}" "$BOX" "docker exec -it -e TERM=xterm-256color noxivision tmux attach -t noxivision" ;;
  copy-token) cmd_copy_token ;;
  set-tunnel-token) shift; cmd_set_tunnel_token "$@" ;;
  create-tunnel) shift; cmd_create_tunnel "$@" ;;
  ask) shift; cmd_ask "$@" ;;
  pair) shift; cmd_pair "$@" ;;
  devices) cmd_devices ;;
  unpair) shift; cmd_unpair "$@" ;;
  restart) compose "restart" ;;
  stop) compose "stop" ;;
  start) compose "up -d" && ready_on "$BOX" ;;
  rollback) cmd_rollback ;;
  move) shift; cmd_move "$@" ;;
  *) sed -n '2,27p' "$0" | sed 's/^# \{0,1\}//'; exit 1 ;;
esac
