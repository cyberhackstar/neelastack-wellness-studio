#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
python3 platform/test_console.py
tmp=$(mktemp -d)
STUDIO_OPERATOR_KEY=$(python3 -c 'import secrets; print(secrets.token_urlsafe(32))')
export STUDIO_OPERATOR_KEY
python3 platform/console.py "$tmp" &
pid=$!
trap 'kill "$pid"; rm -rf "$tmp"' EXIT
curl --fail --retry 4 --retry-connrefused http://127.0.0.1:4099/ -o /dev/null
node platform/smoke.cjs
