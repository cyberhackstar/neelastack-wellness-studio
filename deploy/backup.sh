#!/usr/bin/env bash
# Called by the per-studio timer. Never purge a previous backup automatically.
set -euo pipefail
umask 077
project=${1:?Compose project}
target=${2:?Absolute backup directory}
[[ "$project" =~ ^[a-z][a-z0-9_-]+$ && "$target" = /* ]]
mkdir -p "$target/$project"
target=$(realpath "$target/$project")
exec 9>"$target/.lock"
flock -n 9
container() {
  local ids
  ids=$(docker ps -q --filter "label=com.docker.compose.project=$project" --filter "label=com.docker.compose.service=$1")
  [[ -n "$ids" && "$ids" != *$'\n'* ]] || exit 1
  echo "$ids"
}
db=$(container db)
backend=$(container backend)
media=$(docker inspect -f '{{range .Mounts}}{{if eq .Destination "/media"}}{{.Source}}{{end}}{{end}}' "$backend")
[[ -n "$media" && -d "$media" && "$media" != / && "$target/" != "$media/"* ]]
tmp=$(mktemp -d "$target/.pending.XXXXXX")
trap 'rm -rf -- "$tmp"' EXIT
docker exec "$db" pg_dump -U wellness -Fc wellness > "$tmp/studio.dump"
docker exec -i "$db" pg_restore --list < "$tmp/studio.dump" > /dev/null
tar -C "$media" -czf "$tmp/media.tar.gz" .
tar -tzf "$tmp/media.tar.gz" > /dev/null
docker exec "$backend" tar --exclude='*.part' -C /uploads -czf - . > "$tmp/uploads.tar.gz"
tar -tzf "$tmp/uploads.tar.gz" > /dev/null
(cd "$tmp" && sha256sum studio.dump media.tar.gz uploads.tar.gz > SHA256SUMS)
mv -T "$tmp" "$target/$(date -u +%Y%m%dT%H%M%SZ)"
echo "Backup complete for $project"
