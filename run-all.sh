#!/usr/bin/env bash
# Starts the whole system on this machine (no Docker). Same as run-all.ps1.
#   vendor stub   http://localhost:9090   (vendor's own UI)
#   backend       http://localhost:8080   (API + dispatcher)
#   adjuster UI   http://localhost:5173
#   tracker UI    http://localhost:5174/<tracking code>
#
#   ./run-all.sh            build if needed, start everything, wait until it answers, Ctrl+C stops it all
#   ./run-all.sh --build    force a rebuild of the jars first
#   ./run-all.sh --reset    delete the local database first (re-seeds CLM-1001..1003)
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p .tmp logs

BUILD=0; RESET=0
for a in "$@"; do
  case "$a" in
    --build) BUILD=1 ;;
    --reset) RESET=1 ;;
    *) echo "unknown option $a"; exit 2 ;;
  esac
done

port_busy() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }
for port in 9090 8080 5173 5174; do
  if port_busy "$port"; then
    echo "Port $port is already in use. Stop whatever is listening there and run again."; exit 1
  fi
done

[ "$RESET" = 1 ] && rm -rf data && echo "Local database deleted."

if [ "$BUILD" = 1 ] || [ ! -f backend/target/backend-0.1.0.jar ] || [ ! -f vendor-stub/target/vendor-stub-0.1.0.jar ]; then
  echo "Building backend and vendor stub..."
  mvn -B -q -DskipTests package
fi
for ui in adjuster-ui tracker-ui; do
  [ -d "$ui/node_modules" ] || { echo "Installing $ui dependencies..."; (cd "$ui" && npm install --no-audit --no-fund); }
done

# On some Windows 11 builds the JDK cannot open a Selector (and so cannot serve HTTP) unless this is set.
UNIX="-Djdk.net.unixdomain.tmpdir=./.tmp"
PIDS=()
cleanup() { echo; echo "Stopping..."; for p in "${PIDS[@]:-}"; do [ -n "$p" ] && kill "$p" 2>/dev/null || true; done; }
trap cleanup EXIT INT TERM

start() { # name, command...
  local name=$1; shift
  "$@" >"logs/$name.log" 2>"logs/$name.err.log" &
  PIDS+=("$!")
  echo "started $name (pid $!), log: logs/$name.log"
}
wait_ready() { # name, url
  for _ in $(seq 1 90); do
    if curl -fsS -o /dev/null --max-time 2 "$2"; then echo "$1 is up"; return 0; fi
    sleep 1
  done
  echo "$1 did not answer at $2 within 90 s. See logs/."; exit 1
}

start vendor-stub java "$UNIX" -jar vendor-stub/target/vendor-stub-0.1.0.jar
start backend java "$UNIX" -jar backend/target/backend-0.1.0.jar
start adjuster-ui node adjuster-ui/node_modules/vite/bin/vite.js adjuster-ui --port 5173 --strictPort
start tracker-ui node tracker-ui/node_modules/vite/bin/vite.js tracker-ui --port 5174 --strictPort

wait_ready "vendor stub" http://localhost:9090/
wait_ready "backend" http://localhost:8080/api/claims
wait_ready "adjuster UI" http://localhost:5173/
wait_ready "tracker UI" http://localhost:5174/

cat <<'MSG'

Everything is running:
  Adjuster   http://localhost:5173
  Vendor     http://localhost:9090
  Tracker    http://localhost:5174/<tracking code>   (the claim page shows the link)
  API        http://localhost:8080/api/claims
Press Ctrl+C to stop everything.
MSG
wait
