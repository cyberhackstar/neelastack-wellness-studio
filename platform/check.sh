#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
python3 platform/test_console.py
python3 platform/test_operations.py
tmp=$(mktemp -d)
STUDIO_OPERATOR_KEY=$(python3 -c 'import secrets; print(secrets.token_urlsafe(32))')
export STUDIO_OPERATOR_KEY STUDIO_INBOX="$tmp/applications"
python3 platform/console.py "$tmp/registry" &
pid=$!
python3 platform/signup.py "$STUDIO_INBOX" http://127.0.0.1:4100 &
intake=$!
trap 'kill "$pid" "$intake"; rm -rf "$tmp"' EXIT
curl --fail --retry 4 --retry-connrefused http://127.0.0.1:4099/ -o /dev/null
curl --fail --retry 4 --retry-connrefused http://127.0.0.1:4100/ -o /dev/null
node platform/smoke.cjs
# Test the managed release path without starting containers or contacting a provider.
mkdir "$tmp/deploy"
python3 platform/prepare.py "$tmp/registry" lotus "$tmp/deploy/lotus.env" "$tmp/deploy/media"
sed -i 's/^SMTP_HOST=$/SMTP_HOST=mail.invalid/;s/^SMTP_USER=$/SMTP_USER=test/;s/^SMTP_PASSWORD=$/SMTP_PASSWORD=test/;s/^MAIL_FROM=$/MAIL_FROM=studio@example.invalid/' "$tmp/deploy/lotus.env"
python3 deploy/release.py --studio lotus production "$tmp/deploy/lotus.env"
sed -i 's/^WEB_PORT=.*/WEB_PORT=4182/' "$tmp/deploy/lotus.env"
if python3 deploy/release.py --studio lotus production "$tmp/deploy/lotus.env"; then
  echo "Unexpected acceptance of mismatched port"
  exit 1
fi
