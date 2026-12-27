#!/bin/sh
set -eu
origin=${STUDIO_ORIGIN:-}
[ -n "$origin" ] || exit 0
case "$origin" in
  https://*) host=${origin#https://} ;;
  *) exit 1 ;;
esac
case "$host" in
  ''|*[!a-zA-Z0-9.-]*) exit 1 ;;
esac
cd /opt/production-pages
find . -type f -exec sh -ec '
  origin=$1
  shift
  for file do
    sed "s|https://studio-origin[.]invalid|$origin|g" "$file" > "/usr/share/nginx/html/$file"
  done
' sh "$origin" {} +
