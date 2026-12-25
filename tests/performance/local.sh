#!/usr/bin/env bash
# Run one workload against a disposable PostgreSQL cluster. No project .env required.
set -euo pipefail
cd "$(dirname "$0")/../.."
export PATH="$(pg_config --bindir):$PATH"
case "${1:-}" in
    browser|socket|cache|uncached|race|baseline) ;;
    *) echo "Usage: bash tests/performance/local.sh browser|socket|cache|uncached|race|baseline" >&2; exit 2 ;;
esac

export APP_DB_PASSWORD=$(openssl rand -hex 32)
export MIGRATION_DB_PASSWORD=$(openssl rand -hex 32)
export SERVER_PORT=18085
if [[ ${1:-} == browser ]]; then export SERVER_PORT=8080; fi
python3 - "$SERVER_PORT" <<'PYPORT'
import socket, sys
with socket.socket() as listener:
    listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    listener.bind(('127.0.0.1', int(sys.argv[1])))
PYPORT
work=$(mktemp -d)
export PGHOST="$work" PGPORT=55439 PGUSER=postgres PGDATABASE=postgres
export SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:$PGPORT/postgres"
export SG_WORK="$work"
cleanup() {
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
if [[ $1 == cache ]]; then
    cache_id=$(docker run -d -p 127.0.0.1::6379 redis:8.12.2-alpine redis-server --save "" --appendonly no)
    endpoint=$(docker port "$cache_id" 6379/tcp)
    export SG_CACHE_ID="$cache_id" SPRING_DATA_REDIS_PORT="${endpoint##*:}" GUARDIAN_REDIS_CACHE=true
fi
java -jar backend/target/spoilerguardian-0.0.1-SNAPSHOT.jar >"$work/api.log" 2>&1 &
server=$!
for attempt in {1..120}; do
    kill -0 "$server" || { tail -30 "$work/api.log"; exit 1; }
    if grep -q "Started SpoilerGuardianApplication" "$work/api.log" && curl -fs "http://127.0.0.1:$SERVER_PORT/actuator/health" >/dev/null; then
        python3 tests/performance/discussions.py "$@"
        exit
    fi
    sleep 1
done
exit 1
