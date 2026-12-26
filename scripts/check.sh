#!/usr/bin/env bash
# Runs the checks of this project, one part at a time, under the memory cap.
#
#   bash scripts/check.sh                every part
#   bash scripts/check.sh server web     only these: light, server, web, android
#
# Needs root on Linux or WSL, because the cap is a systemd job, and the tools that
# scripts/setup-wsl-tools.sh installs or the same ones from your distribution.
#
# The sources are copied to /var/tmp/onepunch-check first. Nothing is installed or
# built in this folder, so it can stay on a Windows drive. The copy keeps its
# dependencies and build output, which makes the next run much shorter.
# Results go to build/checks/<time>; PASSED.txt is there only when all parts passed.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
copy=/var/tmp/onepunch-check
cache=/var/tmp/onepunch-cache
results="$copy/build/results"

use_tools() {
  export HOME="${HOME:-/root}"
  # shellcheck disable=SC1091
  if [[ -f /opt/onepunch-tools/env.sh ]]; then source /opt/onepunch-tools/env.sh; fi
  if [[ -z "${JAVA_HOME:-}" ]]; then
    for jdk in /usr/lib/jvm/temurin-17-jdk /usr/lib/jvm/java-17-openjdk /usr/lib/jvm/java-17-*; do
      if [[ -x "$jdk/bin/javac" ]]; then export JAVA_HOME="$jdk"; break; fi
    done
  fi
  export ANDROID_HOME="${ANDROID_HOME:-/var/tmp/onepunch-android-sdk}"
  export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$cache/gradle}"
  export GOCACHE="$cache/go" GOPATH="$cache/go-path" GOMAXPROCS=2 CGO_ENABLED=1
  export npm_config_cache="$cache/npm" npm_config_update_notifier=false
  export npm_config_audit=false npm_config_fund=false
}

# ---- The parts. Each one runs in the copy, inside the cap.

part_light() {
  node --max-old-space-size=128 scripts/check-light.mjs
  python3 -m unittest discover -s scripts -p 'test_release*.py'
  python3 scripts/release_config.py
}

part_server() {
  cd server
  local badly_formatted
  badly_formatted="$(gofmt -l .)"
  if [[ -n "$badly_formatted" ]]; then echo "Run gofmt on: $badly_formatted"; return 1; fi
  go vet ./...
  GOOS=windows go vet ./...
  go test -race ./...
}

install_web() {
  # The hash of the last install is kept, so npm runs only when the lockfile changed.
  local lock
  lock="$(sha256sum web/package-lock.json | cut -d' ' -f1)"
  if [[ "$(cat web/node_modules/.lock 2>/dev/null || true)" != "$lock" ]]; then
    npm ci --prefix web
    echo "$lock" > web/node_modules/.lock
  fi
}

use_browser() {
  if [[ -n "${PLAYWRIGHT_MODULE:-}" ]]; then return; fi
  export PLAYWRIGHT_BROWSERS_PATH="$cache/browsers"
  export PLAYWRIGHT_MODULE="$cache/playwright/node_modules/playwright/index.mjs"
  if [[ ! -f "$PLAYWRIGHT_MODULE" ]]; then
    npm install --prefix "$cache/playwright" --no-save playwright@1.56.1
    node "$cache/playwright/node_modules/playwright/cli.js" install --only-shell chromium
  fi
}

part_web() {
  install_web
  npm run build --prefix web
  use_browser
  bash scripts/make-bundle.sh
  python3 scripts/check_release_bundle.py

  # A new data file every time: these checks write to it.
  local data port
  data="$(mktemp -d /var/tmp/onepunch-qa-XXXXXX)"
  port="$(python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
  build/onepunch-api -addr "127.0.0.1:$port" -data "$data/state.json" -catalog shared/catalog.json -web web/dist > "$results/web-server-log.txt" 2>&1 &
  local server=$!
  # shellcheck disable=SC2064
  trap "kill $server 2>/dev/null; wait $server 2>/dev/null; rm -rf '$data'" EXIT
  for _ in {1..50}; do
    if curl --fail --silent "http://127.0.0.1:$port/api/health" > /dev/null; then break; fi
    sleep 0.2
  done
  ONEPUNCH_QA_URL="http://127.0.0.1:$port" ONEPUNCH_QA_OUT="$results/web-screens" node scripts/check_web.mjs
}

part_android() {
  cd android
  # Results of an earlier run must never look like new ones.
  rm -rf app/build/test-results app/build/reports
  gradle() {
    bash ./gradlew --no-daemon --max-workers=2 --console=plain -Pkotlin.compiler.execution.strategy=in-process \
      '-Dorg.gradle.jvmargs=-Xmx1100m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8' "$@"
  }
  export ONEPUNCH_SCREENS="$results/android-screens"
  gradle :app:assembleDebug :app:testDebugUnitTest
  gradle :app:lintDebug
  cp app/build/outputs/apk/debug/app-debug.apk "$results/onepunch-debug.apk"
  (cd "$results" && sha256sum onepunch-debug.apk | tee apk-sha256.txt)
  cp -r app/build/test-results/testDebugUnitTest "$results/android-tests"
  python3 - "$results/android-tests" <<'PY'
import pathlib, sys, xml.etree.ElementTree as xml
suites = [xml.parse(path).getroot() for path in pathlib.Path(sys.argv[1]).glob('TEST-*.xml')]
count = {key: sum(int(suite.get(key)) for suite in suites) for key in ('tests', 'failures', 'errors', 'skipped')}
print(', '.join(f'{value} {key}' for key, value in count.items()))
sys.exit(not count['tests'] or any(count[key] for key in ('failures', 'errors', 'skipped')))
PY
}

if [[ "${1:-}" == --part ]]; then
  use_tools
  cd "$copy"
  mkdir -p "$results"
  "part_$2"
  exit
fi

# ---- Outside the cap: look for tools, copy the sources, start the parts.

parts=("$@")
if (( ! ${#parts[@]} )); then parts=(light server web android); fi
for part in "${parts[@]}"; do
  if [[ ! "$part" =~ ^(light|server|web|android)$ ]]; then
    echo 'Usage: check.sh [light] [server] [web] [android]' >&2
    exit 2
  fi
done
use_tools

missing=()
need() { command -v "$1" > /dev/null || missing+=("$2"); }
need systemd-run 'systemd, for the memory cap'
need git git
need node 'Node 22'
need python3 'Python 3'
if [[ " ${parts[*]} " =~ \ (server|web)\  ]]; then need go 'Go 1.26'; need cc 'a C compiler, for the race detector'; need curl curl; fi
if [[ " ${parts[*]} " == *' android '* ]]; then
  if [[ ! -x "${JAVA_HOME:-}/bin/javac" ]] || ! "$JAVA_HOME/bin/java" -version 2>&1 | grep -q 'version "17\.'; then missing+=('JDK 17, with JAVA_HOME'); fi
  if [[ ! -d "$ANDROID_HOME/platforms/android-36" || ! -d "$ANDROID_HOME/build-tools/36.0.0" ]]; then
    missing+=("Android platform 36 and build-tools 36.0.0 in $ANDROID_HOME")
  fi
fi
if (( ${#missing[@]} )); then
  printf 'Missing:\n' >&2
  printf '  - %s\n' "${missing[@]}" >&2
  exit 1
fi

mkdir -p "$copy"
rm -rf "$copy/build"
find "$copy" -mindepth 1 \( -path "$copy/web/node_modules" -o -path "$copy/android/.gradle" -o -path "$copy/android/app/build" \) -prune \
  -o -type f -print0 | xargs -0 --no-run-if-empty rm -f
in_git() { git -c "safe.directory=$root" -C "$root" "$@"; }
in_git ls-files -z --cached --others --exclude-standard |
  while IFS= read -r -d '' file; do if [[ -f "$root/$file" ]]; then printf '%s\0' "$file"; fi; done |
  tar -C "$root" --null --files-from=- -cf - | tar -C "$copy" -xf -

report="$root/build/checks/$(date +%Y-%m-%d-%H%M%S)"
mkdir -p "$report" "$results"
finish() {
  cp -r "$results/." "$report/"
  # systemd runs the parts as root; the reports belong to whoever owns the project.
  chown -R "$(stat -c '%u:%g' "$root")" "$root/build/checks" 2>/dev/null || true
  echo "Results: $report"
}
trap finish EXIT
{
  echo "commit $(in_git rev-parse HEAD)"
  in_git status --short
} > "$results/source.txt"
(cd "$copy" && in_git ls-files -z --cached --others --exclude-standard |
  while IFS= read -r -d '' file; do if [[ -f "$file" ]]; then sha256sum "$file"; fi; done) > "$results/source-sha256.txt"

for part in "${parts[@]}"; do
  echo
  echo "== $part"
  (cd "$copy" && bash scripts/local-limited.sh bash scripts/check.sh --part "$part") 2>&1 | tee "$results/$part.txt"
done
echo "Passed: ${parts[*]}" | tee "$results/PASSED.txt"
