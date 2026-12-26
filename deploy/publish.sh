#!/usr/bin/env bash
set -euo pipefail
output=--load
if [[ ${1:-} == --publish ]]; then
  [[ "$GITHUB_REF" == refs/heads/main ]]
  output=--push
  echo "$GH_TOKEN" | docker login ghcr.io -u "$GITHUB_ACTOR" --password-stdin
  unset GH_TOKEN
  trap 'docker logout ghcr.io' EXIT
fi
build_image() {
  local service=$1 file=$2 context=$3
  shift 3
  docker buildx build --platform linux/arm64 "$output" \
    --label "org.opencontainers.image.revision=$GITHUB_SHA" \
    --label "org.opencontainers.image.source=$GITHUB_SERVER_URL/$GITHUB_REPOSITORY" \
    --metadata-file "$RUNNER_TEMP/$service.json" \
    -t "ghcr.io/$GITHUB_REPOSITORY_OWNER/wellness-$service:$GITHUB_SHA" \
    -f "$file" "$@" "$context"
}
build_image backend deploy/api.Dockerfile . --build-arg JAR_STAGE=verified
build_image web deploy/web.Dockerfile .
build_image mailbox ci/mail.Dockerfile ci
if [[ "$output" == --load ]]; then
  for service in backend web mailbox; do
    ref="ghcr.io/$GITHUB_REPOSITORY_OWNER/wellness-$service:$GITHUB_SHA"
    test "$(docker image inspect -f '{{.Architecture}}' "$ref")" = arm64
  done
  exit 0
fi
jq -n --arg revision "$GITHUB_SHA" --slurpfile api "$RUNNER_TEMP/backend.json" \
  --slurpfile web "$RUNNER_TEMP/web.json" --slurpfile mail "$RUNNER_TEMP/mailbox.json" \
  '{revision:$revision,images:{backend:$api[0]["containerimage.digest"],
    web:$web[0]["containerimage.digest"],mailbox:$mail[0]["containerimage.digest"]}}' > images.json
