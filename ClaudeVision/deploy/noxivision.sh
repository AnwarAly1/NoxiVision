#!/usr/bin/env bash
# Noxi Vision's server side on a box, run from the laptop. See HOSTING.md.
#
#   noxivision.sh setup [commit]        first time on a box: the folder's contents, .env, first push
#   noxivision.sh push [commit]         send the committed channel and deploy/box, rebuild, restart
#   noxivision.sh status                container, health seen from here, release, state size, log
#   noxivision.sh logs [lines]          the supervisor's log
#   noxivision.sh attach                the Claude session (sign in there once); leave it with Ctrl-b d
#   noxivision.sh copy-token            the laptop's channel token to the box, file to file
#   noxivision.sh ask ["text"]          a text message to Claude on the box, and its reply
#   noxivision.sh restart | stop | start
#   noxivision.sh rollback              back to the release before the last push
#   noxivision.sh move <user@box> [address]
#                                       everything to another box; the old one is stopped, not deleted
#
# NOXIVISION_SSH names the box (default: noxideus@10.0.0.141, NoxForge's main box, through
# WireGuard). It is a bash script, so it runs from fish as it is.
set -euo pipefail

BOX=${NOXIVISION_SSH:-noxideus@10.0.0.141}
DIR=/srv/noxivision
ROOT=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
SSH_OPTS=(-o BatchMode=yes -o ConnectTimeout=10)
STAGE=
trap '[ -z "$STAGE" ] || rm -rf "$STAGE"' EXIT

die() { printf 'noxivision: %s\n' "$*" >&2; exit 1; }
on() { local host=$1; shift; ssh "${SSH_OPTS[@]}" "$host" "$@"; }
box() { on "$BOX" "$@"; }
compose_on() { local host=$1; shift; on "$host" "cd $DIR && docker compose $*"; }
compose() { compose_on "$BOX" "$@"; }

# The folder must exist and belong to the SSH user; making it in /srv needs root, once.
need_folder() {
  local host=$1
  on "$host" true || die "cannot reach $host over SSH (is WireGuard up?)"
  on "$host" 'docker version >/dev/null 2>&1 && docker compose version >/dev/null 2>&1' \
    || die "$host: this user cannot run docker (it must be in the docker group)"
  if ! on "$host" "test -d $DIR && test -w $DIR"; then
    printf '%s needs the folder %s, made once as root. On that box, run:\n\n  sudo install -d -o %s -g %s -m 750 %s\n\nThen run this again.\n' \
      "$host" "$DIR" "$(on "$host" 'id -un')" "$(on "$host" 'id -gn')" "$DIR"
    exit 2
  fi
}

# .env from the release's env.example, with the host's address and user ids.
make_env() {
  local host=$1 bind=${2:-}
  if [ -z "$bind" ]; then
    bind=$(on "$host" "ip -4 route get 1.1.1.1 | sed -n 's/.* src \([0-9.]*\).*/\1/p'")
  fi
  [[ $bind =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "$host: no usable address ('$bind'); pass one"
  on "$host" "set -e; cd $DIR; umask 077; [ -f .env ] || cp release/env.example .env; u=\$(id -u); g=\$(id -g);
    sed -i -e 's/^NOXIVISION_BIND=.*/NOXIVISION_BIND=$bind/' -e \"s/^NOXIVISION_UID=.*/NOXIVISION_UID=\$u/\" -e \"s/^NOXIVISION_GID=.*/NOXIVISION_GID=\$g/\" .env"
  echo ".env on $host: the phone connects to $bind; the session runs as $(on "$host" 'echo "$(id -un) ($(id -u))"')"
}

# The committed channel and deploy/box, as /srv/noxivision/release; the one before is kept.
send_release() {
  local rev=${1:-HEAD} sha
  sha=$(git -C "$ROOT" rev-parse --short=12 "$rev^{commit}")
  if [ -n "$(git -C "$ROOT" status --porcelain -- ClaudeVision/channel ClaudeVision/deploy/box)" ]; then
    echo "note: ClaudeVision/channel or ClaudeVision/deploy/box has changes that are not committed; only commit $sha is sent"
  fi
  STAGE=$(mktemp -d)
  git -C "$ROOT" archive "$sha" ClaudeVision/channel ClaudeVision/deploy/box | tar -x -C "$STAGE"
  mkdir "$STAGE/release"
  cp -a "$STAGE/ClaudeVision/deploy/box/." "$STAGE/release/"
  cp -a "$STAGE/ClaudeVision/channel" "$STAGE/release/channel"
  printf '%s %s\n' "$sha" "$(date -u +%Y-%m-%dT%H:%MZ)" >"$STAGE/release/RELEASE"
  tar -C "$STAGE/release" -czf - . | box "set -e; cd $DIR; rm -rf release.incoming; mkdir release.incoming
    tar -xzf - -C release.incoming
    rm -rf release.previous; if [ -d release ]; then mv release release.previous; fi
    mv release.incoming release; cp release/compose.yaml compose.yaml"
  echo "sent $sha to $BOX:$DIR/release"
}

# Waits up to 2 minutes for /health, asked from this laptop: the way the phone will ask.
ready_on() {
  local host=$1 bind port i
  bind=$(on "$host" "sed -n 's/^NOXIVISION_BIND=//p' $DIR/.env")
  port=$(on "$host" "sed -n 's/^NOXIVISION_PORT=//p' $DIR/.env")
  port=${port:-18790}
  for i in $(seq 24); do
    if curl -fsS -m 5 "http://$bind:$port/health" >/dev/null 2>&1; then
      echo "the channel answers at http://$bind:$port/health (asked from this laptop, through WireGuard)"
      return 0
    fi
    sleep 5
  done
  echo "the channel is not answering at http://$bind:$port yet. Claude may need signing in, or a dialog is waiting: noxivision.sh attach"
  compose_on "$host" "logs --tail 12 --no-log-prefix"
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
  compose "ps --format 'table {{.Name}}\t{{.Status}}'"
  box "printf 'release: '; cat $DIR/release/RELEASE; printf 'state:   '; du -sh $DIR/state | cut -f1"
  local bind port
  bind=$(box "sed -n 's/^NOXIVISION_BIND=//p' $DIR/.env")
  port=$(box "sed -n 's/^NOXIVISION_PORT=//p' $DIR/.env")
  printf 'health:  '
  curl -fsS -m 5 "http://$bind:${port:-18790}/health" || printf 'no answer from http://%s:%s' "$bind" "${port:-18790}"
  printf '\n--- the supervisor, last lines\n'
  compose "logs --tail 10 --no-log-prefix"
}

# The laptop's channel token file (the channel server's state folder, old name or new).
token_file() {
  local f
  for f in "$HOME/.claude/channels/noxivision/.channel-token" "$HOME/.claude/channels/visionclaude/.channel-token"; do
    if [ -s "$f" ]; then printf '%s\n' "$f"; return 0; fi
  done
  die "no channel token on this laptop"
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

# Sends a text message as the phone does (POST /message), then waits up to 90 s for Claude's reply
# in the channel's activity list. The token goes to curl on stdin: never on a command line or screen.
cmd_ask() {
  local text=${1:-"A test from the laptop: please reply with one short sentence."} tok bind port url since body i reply
  tok=$(token_file)
  bind=$(box "sed -n 's/^NOXIVISION_BIND=//p' $DIR/.env")
  port=$(box "sed -n 's/^NOXIVISION_PORT=//p' $DIR/.env")
  url=http://$bind:${port:-18790}
  since=$(date -u +%Y-%m-%dT%H:%M:%S)
  body=$(python -I -B -c 'import json, sys; print(json.dumps({"text": sys.argv[1]}))' "$text")
  printf 'header = "Authorization: Bearer %s"\n' "$(cat "$tok")" \
    | curl -fsS -m 10 -K - -H 'Content-Type: application/json' --data-binary "$body" "$url/message" >/dev/null \
    || die "the channel at $url did not take the message"
  echo "sent; waiting for Claude's reply"
  for i in $(seq 30); do
    sleep 3
    reply=$(printf 'header = "Authorization: Bearer %s"\n' "$(cat "$tok")" | curl -fsS -m 10 -K - "$url/activity" \
      | python -I -B -c 'import json, sys
since = sys.argv[1]
for e in json.load(sys.stdin)["activity"]:
    if e.get("direction") == "out" and e.get("source") == "claude" and e.get("ts", "") >= since:
        print(e.get("text", "")); break' "$since") || true
    if [ -n "$reply" ]; then echo "Claude: $reply"; return 0; fi
  done
  die "no reply in 90 s: noxivision.sh attach, to see the session"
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

  echo "1/5 stopping the service on $BOX (stopped, not deleted)"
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
  ready_on "$new" || true
  cat <<EOF

Moved. Next:
  - from now on: NOXIVISION_SSH=$new noxivision.sh status
  - in the app: Settings, Server, host: the new address (shown above)
  - the phone's WireGuard: AllowedIPs must include that address
  - $BOX keeps everything, stopped. Remove it only after 14 days, and only with the owner's yes.
EOF
}

case ${1:-} in
  setup) shift; cmd_setup "$@" ;;
  push) shift; cmd_push "$@" ;;
  status) cmd_status ;;
  logs) compose "logs --tail ${2:-50} --no-log-prefix" ;;
  attach) ssh -t "${SSH_OPTS[@]}" "$BOX" "docker exec -it -e TERM=xterm-256color noxivision tmux attach -t noxivision" ;;
  copy-token) cmd_copy_token ;;
  ask) shift; cmd_ask "$@" ;;
  restart) compose "restart" ;;
  stop) compose "stop" ;;
  start) compose "up -d" && ready_on "$BOX" ;;
  rollback) cmd_rollback ;;
  move) shift; cmd_move "$@" ;;
  *) sed -n '2,18p' "$0" | sed 's/^# \{0,1\}//'; exit 1 ;;
esac
