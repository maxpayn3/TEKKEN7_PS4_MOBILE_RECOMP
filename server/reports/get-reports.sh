#!/usr/bin/env bash
# Lists the crash reports on your server and saves the new ones in Download/Tekken7_reports.
set -euo pipefail
URL=${URL:-https://reports.catonix.in}; OUT=${OUT:-/sdcard/Download/Tekken7_reports}
KEY_FILE=${KEY_FILE:-$HOME/.tekken7-reports-key}
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT; chmod 700 "$W"
printf 'header = "Authorization: Bearer %s"\n' "$(cat "$KEY_FILE")" > "$W/auth"
mkdir -p "$OUT"
cursor=""; count=0
while :; do
  curl -fsS -G --config "$W/auth" --data-urlencode "cursor=$cursor" "$URL/v1/reports" > "$W/list"
  python3 -I - "$W/list" > "$W/names" <<'P'
import json, re, sys
d = json.load(open(sys.argv[1]))
print(d.get("cursor") or "")
for r in d["reports"]:
    if re.fullmatch(r"[\dT-]+_[0-9a-f]{8}\.zip", r["name"]):
        about = ", ".join(str(r.get(k) or "?") for k in ("app", "phone", "chip", "crash"))
        print(r["name"], re.sub(r"[^\w .,:()+/?-]", "", about))
P
  { read -r cursor || true
    while read -r name about; do
      count=$((count + 1)); echo "$name  $about"
      [ -s "$OUT/$name" ] || { curl -fsS --config "$W/auth" -o "$W/zip" "$URL/v1/reports/$name" && cp "$W/zip" "$OUT/$name"; }
    done; } < "$W/names"
  [ -n "$cursor" ] || break
done
echo "$count reports, saved in $OUT"
