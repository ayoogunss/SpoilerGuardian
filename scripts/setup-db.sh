#!/usr/bin/env bash
# Run from WSL against the local Compose database only.
set -euo pipefail
cd "$(dirname "$0")/.."
docker compose up -d --wait db

admin=(docker compose exec -T db psql -X -v ON_ERROR_STOP=1 -U postgres -d spoilerguardian)

ensure_login() {
    local role=$1 key=$2 password
    if ! grep -q "^$key=" .env; then
        password=$(openssl rand -hex 32)
        printf '\n%s=%s\n' "$key" "$password" >> .env
    fi
    password=$(sed -n "s/^$key=//p" .env)
    if [[ ! $password =~ ^[0-9a-f]{64}$ ]]; then
        echo "Expected one $key generated with openssl rand -hex 32 in .env." >&2
        exit 1
    fi

    if [[ $("${admin[@]}" -Atc "SELECT count(*) FROM pg_roles WHERE rolname='$role'") == 0 ]]; then
        # psql hashes the password before sending it to PostgreSQL.
        printf '%s\n%s\n' "$password" "$password" | "${admin[@]}" -1 \
            -c "CREATE ROLE $role LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE" \
            -c "\password $role"
    fi

    printf '%s\n' "$password" | docker compose exec -T db psql -X -W -h 127.0.0.1 \
        -U "$role" -d spoilerguardian -c 'SELECT current_user, current_database();'
}

ensure_login guardian_app APP_DB_PASSWORD
ensure_login guardian_migrator MIGRATION_DB_PASSWORD
"${admin[@]}" -c 'GRANT USAGE, CREATE ON SCHEMA public TO guardian_migrator'
