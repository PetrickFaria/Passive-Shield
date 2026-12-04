#!/usr/bin/env bash
set -euo pipefail

log=$(mktemp)
trap 'rm -f "$log"' EXIT
status=0
./gradlew --no-daemon "$@" 2>&1 | tee "$log" || status=$?
if (( status != 0 )); then
    tail -n 100 "$log" | python3 -c '
import sys
text = sys.stdin.read().replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
print("::error title=Gradle validation failed::" + text)
'
    exit "$status"
fi
