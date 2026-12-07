#!/usr/bin/env python3
"""Noxi Vision's Cloudflare Tunnel, made with an API token: for `noxivision.sh create-tunnel`.

For an owner whose dashboard login cannot create tunnels, but who has an API token with
"Account: Cloudflare Tunnel Edit" and "Zone: DNS Edit" on the zone (NoxForge's standby has one).

    python -I -B cloudflare-tunnel.py noxivision.osixlab.com

1. Reads the API token from the terminal, without echo.
2. Finds the tunnel named "noxivision", or creates it (remotely managed).
3. Sets its one route: the public name to http://gate:8080, and 404 for anything else.
4. Points the public name at the tunnel (a proxied CNAME). Any other record with that name is
   deleted only after the owner says yes.
5. Writes the tunnel's token to stdout, for noxivision.sh to send to the box.

Running it again changes nothing that is already right. Neither token is ever printed: the tunnel
token goes only to stdout, and it refuses to run when stdout is a terminal.
"""
import getpass
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

API = "https://api.cloudflare.com/client/v4"
TUNNEL_NAME = "noxivision"
SERVICE = "http://gate:8080"


def say(*parts):
    print(*parts, file=sys.stderr, flush=True)


# The questions go to the terminal itself: stdout is the tunnel token, and stdin may be anything.
# (A terminal opened "r+" in text mode fails: it cannot seek. So one handle each way.)
def ask(prompt):
    with open("/dev/tty", "w") as out, open("/dev/tty") as inp:
        out.write(prompt)
        out.flush()
        return inp.readline().strip()


def ask_secret(prompt):
    # getpass reads from /dev/tty without echo, and writes its prompt there.
    return getpass.getpass(prompt).strip()


class Cloudflare:
    def __init__(self, token):
        self._token = token

    def call(self, method, path, body=None):
        req = urllib.request.Request(
            API + path,
            method=method,
            data=None if body is None else json.dumps(body).encode(),
            headers={
                "Authorization": "Bearer " + self._token,
                "Content-Type": "application/json",
                "User-Agent": "noxivision-setup",
            },
        )
        where = f"{method} {path.split('?')[0]}"
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                data = json.load(r)
        except urllib.error.HTTPError as e:
            try:
                data = json.load(e)
            except ValueError:
                raise SystemExit(f"Cloudflare: {where}: HTTP {e.code}")
        except urllib.error.URLError as e:
            raise SystemExit(f"Cloudflare unreachable: {e.reason}")
        if not data.get("success"):
            errors = "; ".join(f"{x.get('code')}: {x.get('message')}" for x in data.get("errors") or [])
            raise SystemExit(f"Cloudflare refused {where}: {errors or 'no reason given'}")
        return data["result"]


def zone_and_account(cf, zone_name):
    """The zone's and account's ids: looked up, or pasted when the token may not list zones."""
    try:
        zones = cf.call("GET", "/zones?" + urllib.parse.urlencode({"name": zone_name}))
    except SystemExit as e:
        if "invalid" in str(e).lower():
            raise SystemExit(f"{e}. Check that the whole API token was pasted")
        say(f"({e})")
        zones = []
    if zones:
        z = zones[0]
        return z["id"], z["account"]["id"]
    say(f"The token cannot look up {zone_name} by name. Both ids are on the domain's Overview page,")
    say("in the right-hand column under API (they are not secret).")
    zone_id = ask("Zone ID: ")
    account_id = ask("Account ID: ")
    for v in (zone_id, account_id):
        if not re.fullmatch(r"[0-9a-f]{32}", v):
            raise SystemExit("an id is 32 characters, 0-9 and a-f")
    return zone_id, account_id


def main():
    if len(sys.argv) != 2 or not re.fullmatch(r"[a-z0-9-]+(\.[a-z0-9-]+){2,}", sys.argv[1]):
        raise SystemExit("usage: cloudflare-tunnel.py <public name, e.g. noxivision.osixlab.com>")
    if sys.stdout.isatty():
        raise SystemExit("run this through noxivision.sh create-tunnel: it writes the tunnel token to stdout")
    host = sys.argv[1]
    zone_name = host.split(".", 1)[1]

    say("The Cloudflare API token with Tunnel Edit and DNS Edit on " + zone_name + " (NoxForge's")
    say("standby keeps one as CF_API_TOKEN). Paste it; nothing shows; then press Enter.")
    # The value alone, or the whole line from standby.env (CF_API_TOKEN=..., quoted or not).
    api_token = re.sub(r"^(export\s+)?CF_API_TOKEN=", "", ask_secret("API token: ")).strip().strip("'\"")
    if not re.fullmatch(r"[A-Za-z0-9_-]{20,}", api_token):
        raise SystemExit("that does not look like a Cloudflare API token")
    cf = Cloudflare(api_token)

    zone_id, account_id = zone_and_account(cf, zone_name)
    say(f"zone {zone_name}: found")

    tunnels = cf.call("GET", f"/accounts/{account_id}/cfd_tunnel?"
                      + urllib.parse.urlencode({"name": TUNNEL_NAME, "is_deleted": "false"}))
    if tunnels:
        tunnel_id = tunnels[0]["id"]
        say(f"tunnel {TUNNEL_NAME}: already there ({tunnel_id}); using it")
    else:
        tunnel_id = cf.call("POST", f"/accounts/{account_id}/cfd_tunnel",
                            {"name": TUNNEL_NAME, "config_src": "cloudflare"})["id"]
        say(f"tunnel {TUNNEL_NAME}: created ({tunnel_id})")

    cf.call("PUT", f"/accounts/{account_id}/cfd_tunnel/{tunnel_id}/configurations",
            {"config": {"ingress": [{"hostname": host, "service": SERVICE},
                                    {"service": "http_status:404"}]}})
    say(f"route: {host} -> {SERVICE}; anything else -> 404")

    target = f"{tunnel_id}.cfargotunnel.com"
    records = cf.call("GET", f"/zones/{zone_id}/dns_records?" + urllib.parse.urlencode({"name": host}))
    right = [r for r in records if r["type"] == "CNAME" and r["content"] == target]
    for r in records:
        if r in right:
            continue
        mode = "proxied" if r.get("proxied") else "DNS only"
        article = "an" if r["type"][0] in "AEIOU" else "a"
        answer = ask(f"{host} has {article} {r['type']} record ({r['content']}, {mode}). The tunnel needs"
                     " the name: delete that record? [y/N] ")
        if answer.lower() not in ("y", "yes"):
            raise SystemExit("DNS left as it was. The tunnel exists, but the name does not lead to it yet")
        cf.call("DELETE", f"/zones/{zone_id}/dns_records/{r['id']}")
        say(f"deleted the {r['type']} record")
    if right:
        say(f"DNS: {host} already leads to the tunnel")
    else:
        cf.call("POST", f"/zones/{zone_id}/dns_records",
                {"type": "CNAME", "name": host, "content": target, "proxied": True,
                 "comment": "Noxi Vision: Cloudflare Tunnel to /srv/noxivision"})
        say(f"DNS: {host} -> the tunnel (proxied CNAME)")

    tunnel_token = cf.call("GET", f"/accounts/{account_id}/cfd_tunnel/{tunnel_id}/token")
    if not isinstance(tunnel_token, str) or not tunnel_token.startswith("eyJ"):
        raise SystemExit("Cloudflare did not give the tunnel's token")
    print(tunnel_token)


if __name__ == "__main__":
    main()
