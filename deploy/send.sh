#!/usr/bin/env bash
set -euo pipefail
umask 077
[[ "$VM_HOST" =~ ^[a-zA-Z0-9][a-zA-Z0-9.-]*$ && "$VM_USER" =~ ^[a-z_][a-z0-9_-]*$ ]]
[[ "$REVISION" =~ ^[0-9a-f]{40}$ ]]
if [[ "$ACTION" == uat ]]; then
  [[ "$REVISION" == "$GITHUB_SHA" ]]
  STUDIO=''
else
  [[ "$ACTION" == production || "$ACTION" == rollback ]]
  [[ "$STUDIO" =~ ^[a-z][a-z0-9-]{1,36}$ ]]
  [[ "$ACTION" == rollback || "$REVISION" == "$GITHUB_SHA" ]]
fi
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
printf '%s\n' "$VM_KEY" > "$tmp/key"
printf '%s\n' "$VM_KNOWN_HOSTS" > "$tmp/known"
unset VM_KEY VM_KNOWN_HOSTS
remote=(ssh -i "$tmp/key" -o IdentitiesOnly=yes -o BatchMode=yes -o ConnectTimeout=15
  -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$tmp/known" "$VM_USER@$VM_HOST")
git archive --format=tar HEAD deploy platform ci docker-compose.yml .env.example > "$tmp/runtime.tar"
if [[ "$ACTION" == uat ]]; then
  tar -rf "$tmp/runtime.tar" images.json
fi
# Only validated arguments enter the remote command. The bundle contains no credentials.
"${remote[@]}" "set -eu
  umask 077
  mkdir -p ~/apps/wellness/releases
  cd ~/apps/wellness/releases
  dir=\$(mktemp -d release.XXXXXXXX)
  cd \"\$dir\"
  tar -xf -
  python3 deploy/promote.py $ACTION $REVISION $STUDIO" < "$tmp/runtime.tar"
