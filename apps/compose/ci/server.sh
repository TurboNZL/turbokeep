#!/bin/sh
# Starts a throwaway TurboKeep on :47901 from the built server and makes the first account. Leaves TK_* in $GITHUB_ENV.
set -eu
dir=$(mktemp -d)
TURBOKEEP_DATA=$dir TURBOKEEP_WEB=$PWD/apps/web/dist nohup node apps/server/dist/server.mjs >"$dir/server.log" 2>&1 &
for _ in $(seq 1 60); do curl -sf http://127.0.0.1:47901/api/health >/dev/null && break; sleep 0.5; done
code=$(sed -n 's/.*setup code: *\([^ ]*\).*/\1/p' "$dir/server.log" | head -1)
curl -sf http://127.0.0.1:47901/api/auth/register -H 'Content-Type: application/json' -d "{\"username\":\"tester\",\"password\":\"test-password-1\",\"setupCode\":\"$code\",\"device\":\"ci\"}" >"$dir/account.json"
token=$(node -e 'console.log(require(process.argv[1]).token)' "$dir/account.json")
{ echo "TK_SERVER=http://127.0.0.1:47901"; echo "TK_USER=tester"; echo "TK_PASSWORD=test-password-1"; echo "TK_TOKEN=$token"; } >> "$GITHUB_ENV"
