#!/usr/bin/env bash
# Makes the place on your own Cloudflare account that takes the crash reports of players:
#   1. a private store called tekken7-reports (Workers KV, free plan)
#   2. a small program called tekken7-reports (Worker, free plan)
#   3. its address, reports.catonix.in
# It changes nothing else there. It asks for a Cloudflare API token and doesn't save it.
set -euo pipefail
HOST=${HOST:-reports.catonix.in}; ZONE=${ZONE:-catonix.in}; NAME=tekken7-reports
API=${API:-https://api.cloudflare.com/client/v4}
KEY_FILE=${KEY_FILE:-$HOME/.tekken7-reports-key}
cd "$(dirname "$0")"
for t in curl python3; do command -v $t >/dev/null || { echo "Install $t first: pkg install ${t/python3/python}"; exit 1; }; done
if [ -z "${CLOUDFLARE_API_TOKEN:-}" ]; then
  read -rsp "Paste your Cloudflare API token (it stays hidden), then press Enter: " CLOUDFLARE_API_TOKEN; echo
fi
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT; chmod 700 "$W"
# The token goes in a file, so that it never shows in the list of running programs.
printf 'header = "Authorization: Bearer %s"\n' "$CLOUDFLARE_API_TOKEN" > "$W/auth"
call() { curl -sS --config "$W/auth" "$@"; }
pick() { python3 -I -c '
import json, sys
try: d = json.load(sys.stdin)
except ValueError: sys.exit("Cloudflare gave no usable answer")
if not d.get("success"): sys.exit("Cloudflare said no: " + "; ".join(str(e.get("message")) for e in d.get("errors", [])))
r = d.get("result")
exec(sys.argv[1])' "$1"; }

ACCOUNT=$(call "$API/accounts?per_page=50" | pick '
if len(r) != 1: sys.exit("The token must reach exactly one account, it reaches %d" % len(r))
print(r[0]["id"])')
STORE=$(call "$API/accounts/$ACCOUNT/storage/kv/namespaces?per_page=100" | pick 'print(next((n["id"] for n in r if n["title"] == "'$NAME'"), ""))')
if [ -z "$STORE" ]; then
  STORE=$(call -X POST "$API/accounts/$ACCOUNT/storage/kv/namespaces" -H 'content-type: application/json' \
    -d "{\"title\":\"$NAME\"}" | pick 'print(r["id"])')
fi
echo "1 of 3: the private store is there"

[ -s "$KEY_FILE" ] || (umask 077; python3 -I -c 'import secrets; print(secrets.token_hex(24))' > "$KEY_FILE")
STORE=$STORE KEY=$(cat "$KEY_FILE") python3 -I -c '
import json, os
print(json.dumps({"main_module": "worker.mjs", "compatibility_date": "2026-12-01",
  "observability": {"enabled": False},
  "bindings": [
    {"type": "kv_namespace", "name": "REPORTS", "namespace_id": os.environ["STORE"]},
    {"type": "secret_text", "name": "OWNER_KEY", "text": os.environ["KEY"]},
    {"type": "ratelimit", "name": "LIMIT", "namespace_id": "7007", "simple": {"limit": 4, "period": 60}}]}))' > "$W/metadata"
call -X PUT "$API/accounts/$ACCOUNT/workers/scripts/$NAME" -F "metadata=<$W/metadata;type=application/json" \
  -F "worker.mjs=@worker.mjs;filename=worker.mjs;type=application/javascript+module" | pick 'pass'
echo "2 of 3: the program is there"

call -X PUT "$API/accounts/$ACCOUNT/workers/domains" -H 'content-type: application/json' \
  -d "{\"hostname\":\"$HOST\",\"service\":\"$NAME\",\"zone_name\":\"$ZONE\",\"environment\":\"production\"}" | pick 'pass'
echo "3 of 3: the address https://$HOST is set. It can take a few minutes until it answers."
echo "Your own key for reading the reports is in $KEY_FILE. Don't share it."
