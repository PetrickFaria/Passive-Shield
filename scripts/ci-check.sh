#!/usr/bin/env bash
set -euo pipefail

log=$(mktemp)
trap 'rm -f "$log"' EXIT
status=0
"$@" 2>&1 | tee "$log" || status=$?
if (( status != 0 )); then
    tail -n 100 "$log" | python3 -c '
import sys
text = sys.stdin.read()
while text:
    end = text.rfind("\n", 0, 3000) + 1 if len(text) > 3000 else len(text)
    end = end or 3000
    part, text = text[:end], text[end:]
    escaped = part.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    print("::error title=Validation command failed::" + escaped)
'
    exit "$status"
fi
