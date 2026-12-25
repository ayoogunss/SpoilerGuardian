#!/usr/bin/env bash
# Run one workload against a disposable PostgreSQL cluster. No project .env required.
set -euo pipefail
cd "$(dirname "$0")/../.."
export PATH="$(pg_config --bindir):$PATH"
case "${1:-}" in
    browser|socket|relay|cache|uncached|race|baseline|feed|public|cached) ;;
    *) echo "Usage: bash tests/performance/local.sh browser|socket|relay|cache|uncached|race|baseline|feed|public|cached" >&2; exit 2 ;;
esac

export APP_DB_PASSWORD=$(openssl rand -hex 32)
export MIGRATION_DB_PASSWORD=$(openssl rand -hex 32)
export SERVER_PORT=18085
if [[ ${1:-} == browser ]]; then export SERVER_PORT=8080; fi
python3 - "$SERVER_PORT" "$1" <<'PYPORT'
import socket, sys
for port in ([18085, 18086] if sys.argv[2] == 'relay' else [int(sys.argv[1])]):
    with socket.socket() as listener:
        listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        listener.bind(('127.0.0.1', port))
PYPORT
work=$(mktemp -d)
export PGHOST="$work" PGPORT=55439 PGUSER=postgres PGDATABASE=postgres
export SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:$PGPORT/postgres"
export SG_WORK="$work"
cleanup() {
    if [[ -n ${peer:-} ]]; then
        kill "$peer" 2>/dev/null || true
        wait "$peer" || true
    fi
    if [[ -n ${server:-} ]]; then
        kill "$server" 2>/dev/null || true
        wait "$server" || true
    fi
    if [[ -n ${cache_id:-} ]]; then docker rm -fv "$cache_id" >/dev/null; fi
    pg_ctl -D "$work/db" -m fast stop >/dev/null || true
    if [[ -f "$work/db/postmaster.pid" ]]; then return; fi
    python3 -c 'import shutil, sys; shutil.rmtree(sys.argv[1])' "$work"
}
initdb -U postgres -D "$work/db" --auth-local=trust --auth-host=scram-sha-256 >/dev/null
trap cleanup EXIT
pg_ctl -D "$work/db" -l "$work/server.log" -o "-k $work -p $PGPORT -h 127.0.0.1 -c shared_preload_libraries=pg_stat_statements" start
psql -Xq -v ON_ERROR_STOP=1 <<'SQL'
\getenv app APP_DB_PASSWORD
\getenv migration MIGRATION_DB_PASSWORD
CREATE ROLE guardian_app LOGIN PASSWORD :'app';
CREATE ROLE guardian_migrator LOGIN PASSWORD :'migration';
GRANT USAGE, CREATE ON SCHEMA public TO guardian_migrator;
CREATE EXTENSION pg_stat_statements;
SQL
export GUARDIAN_REDIS_CACHE=false GUARDIAN_REDIS_EVENTS=false
if [[ $1 == cache || $1 == cached || $1 == relay ]]; then
    # An automatically assigned Docker port can change after a restart.
    redis_port=$(python3 - <<'PYPORT'
import socket
with socket.socket() as sock:
    sock.bind(('127.0.0.1', 0))
    print(sock.getsockname()[1])
PYPORT
)
    cache_id=$(docker run -d -p "127.0.0.1:$redis_port:6379" redis:8.12.2-alpine redis-server --save "" --appendonly no)
    endpoint=$(docker port "$cache_id" 6379/tcp)
    export SG_CACHE_ID="$cache_id" SPRING_DATA_REDIS_PORT="${endpoint##*:}"
    if [[ $1 == relay ]]; then export GUARDIAN_REDIS_EVENTS=true; else export GUARDIAN_REDIS_CACHE=true; fi
fi
jar=backend/target/spoilerguardian-0.0.1-SNAPSHOT.jar
wait_for_api() {
    for attempt in {1..120}; do
        kill -0 "$1" || { tail -30 "$3"; return 1; }
        if grep -q "Started SpoilerGuardianApplication" "$3" && curl -fs "http://127.0.0.1:$2/actuator/health" >/dev/null; then
            return 0
        fi
        sleep 1
    done
    return 1
}
java -jar "$jar" >"$work/api.log" 2>&1 &
server=$!
wait_for_api "$server" "$SERVER_PORT" "$work/api.log"
if [[ $1 == relay ]]; then
    SERVER_PORT=18086 java -jar "$jar" >"$work/peer.log" 2>&1 &
    peer=$!
    wait_for_api "$peer" 18086 "$work/peer.log"
fi
python3 tests/performance/discussions.py "$@"
