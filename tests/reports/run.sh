#!/usr/bin/env bash
# The report server and its two scripts against a stand-in for Cloudflare, on this machine only.
set -euo pipefail
cd "$(dirname "$0")/../.."
W=$(mktemp -d); trap 'kill $P 2>/dev/null || true; rm -rf "$W"' EXIT
node tests/reports/fake_cloudflare.mjs "$PWD/server/reports/worker.mjs" > "$W/port" 2> "$W/err" & P=$!
for _ in $(seq 50); do [ -s "$W/port" ] && break; sleep 0.1; done
U=http://127.0.0.1:$(cat "$W/port"); export no_proxy=127.0.0.1 NO_PROXY=127.0.0.1
fail() { echo "FAIL: $1"; cat "$W/err"; exit 1; }
is() { [ "$2" = "$3" ] || fail "$1: $2 instead of $3"; }
code() { curl -s -o "$W/out" -w '%{http_code}' "$@"; }
export KEY_FILE="$W/key"
CLOUDFLARE_API_TOKEN=wrong API=$U/api bash server/reports/setup.sh > "$W/o" 2>&1 && fail "a wrong token went through"
grep -q "Cloudflare said no" "$W/o" || fail "a wrong token gives no reason"
for _ in 1 2; do CLOUDFLARE_API_TOKEN=right API=$U/api bash server/reports/setup.sh > "$W/o" 2>&1 || { cat "$W/o"; fail "setup"; }; done
grep -q "3 of 3" "$W/o" || fail "setup did not end"
! grep -q -e right -e "$(cat "$W/key")" "$W/o" || fail "setup shows a secret"
is "stores after two runs" "$(curl -s $U/stores)" 1
is "key file" "$(stat -c %a "$W/key")" 600
python3 -I -c 'import zipfile,sys
z=zipfile.ZipFile(sys.argv[1],"w"); z.writestr("device.txt","x"*500)' "$W/a.zip"
S=(-H 'x-app: 0.1.97' -H 'x-phone: Test <b>1</b>' -H 'x-crash: CRASH 0x10')
is "a report" "$(code "${S[@]}" --data-binary @"$W/a.zip" $U/v1/report)" 201
grep -Eq '"id":"[0-9a-f]{8}"' "$W/out" || fail "no id"
is "not a zip" "$(code -d hello $U/v1/report)" 400
head -c 5000000 /dev/zero > "$W/big"
is "too large" "$(code --data-binary @"$W/big" $U/v1/report)" 413
is "too large, length not told" "$(code -H 'transfer-encoding: chunked' --data-binary @"$W/big" $U/v1/report)" 413
is "too many" "$(code --data-binary @"$W/a.zip" $U/v1/report)" 429
is "list without the key" "$(code $U/v1/reports)" 401
is "list with a wrong key" "$(code -H 'authorization: Bearer x' $U/v1/reports)" 401
URL=$U OUT="$W/got" bash server/reports/get-reports.sh > "$W/o" || fail "get-reports"
grep -q "0.1.97, Test b1/b, ?, CRASH 0x10" "$W/o" || { cat "$W/o"; fail "the list"; }
cmp "$W"/got/*.zip "$W/a.zip" || fail "a report changed on the way"
N=$(basename "$W"/got/*.zip); A="authorization: Bearer $(cat "$W/key")"
is "delete without the key" "$(code -X DELETE $U/v1/reports/$N)" 401
is "delete" "$(code -X DELETE -H "$A" $U/v1/reports/$N)" 200
is "deleted" "$(code -H "$A" $U/v1/reports/$N)" 404
is "another address" "$(code $U/)" 404
curl -s $U/kept | grep -q 127.0.0.1 && fail "the sender's address was stored"
echo "PASS: report server"
