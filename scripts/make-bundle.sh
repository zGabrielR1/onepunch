#!/usr/bin/env bash
# Packs the server, the built web app and the shared data for Linux amd64:
# build/release/onepunch-v<version>-linux-amd64.tar.gz
# Run "npm run build --prefix web" first.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ -f web/dist/index.html ]] || { echo 'Build the web app first: npm run build --prefix web' >&2; exit 1; }
version="$(sed -n 's/^version=//p' shared/release.properties)"
bundle=build/release/onepunch-linux-amd64

rm -rf "$bundle"
mkdir -p "$bundle"/{server,shared,web}
(cd server && CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -trimpath -buildvcs=false -o ../build/onepunch-api .)
cp build/onepunch-api "$bundle/server/"
cp shared/catalog.json shared/licenses.txt "$bundle/shared/"
cp -r web/dist "$bundle/web/"
cp docs/DISTRIBUTION.md "$bundle/README.md"
tar -czf "build/release/onepunch-v$version-linux-amd64.tar.gz" -C build/release onepunch-linux-amd64
echo "Packed build/release/onepunch-v$version-linux-amd64.tar.gz"
