# SpoilerGuardian

A planned community for TV and anime fans to discover shows, track episodes and discuss what they have seen. The server will use each viewer's history to decide which discussions they can read.

## Development status

Day 1 complete. The landing page pairs original live-action and anime artwork in a retro orange and pink palette. The React preview checks two public Spring Boot endpoints. Spring Data JPA connects to PostgreSQL in Docker and Flyway creates the users table. Registration, viewing progress and spoiler authorization are upcoming work. See the [project plan](docs/PROJECT_PLAN.md) for setup steps and acceptance checks.

## Run the backend

Start Docker Desktop with WSL integration. From the repository root in WSL, use JDK 21, OpenSSL and the included Maven Wrapper. The first build downloads Maven 3.9.16 and dependencies.

On a fresh clone, create the local administrator password once. Skip this command if you already have a populated `.env`.

```bash
(set -C; umask 077; openssl rand -hex 32 | sed 's/^/POSTGRES_PASSWORD=/' > .env)
```

The setup script starts PostgreSQL and creates separate application and migration logins. It generates missing passwords in .env and answers psql prompts automatically. Run these commands from the repository root. Export both passwords in each new shell before running tests or the server.

```bash
bash scripts/setup-db.sh
export APP_DB_PASSWORD="$(sed -n 's/^APP_DB_PASSWORD=//p' .env)"
export MIGRATION_DB_PASSWORD="$(sed -n 's/^MIGRATION_DB_PASSWORD=//p' .env)"
cd backend
./mvnw verify
java -jar target/spoilerguardian-0.0.1-SNAPSHOT.jar
```

The server listens on the loopback interface. Open the links below or use curl in another terminal. Stop the process with Ctrl+C before rebuilding the JAR or starting a second instance on the same port. If Maven fails to replace an existing JAR on the Windows mount, stop the server and run `./mvnw clean verify`.

| GET endpoint | Expected HTTP 200 response | Purpose |
| --- | --- | --- |
| [/api/about](http://127.0.0.1:8080/api/about) | `{"name":"SpoilerGuardian"}` | Return the configured public application name |
| [/actuator/health](http://127.0.0.1:8080/actuator/health) | `{"status":"UP"}` | Check application health without exposing details |

Run `./mvnw test` in backend with the database running and both passwords exported. The tests start Spring Boot on a random port and verify both HTTP responses and the PostgreSQL login’s privileges.

## Run the frontend

Leave the backend running. In a second WSL terminal from the repository root, use Node 24 and npm.

```bash
cd frontend
npm ci
npm run build
npm run dev
```

Open [the local preview](http://127.0.0.1:5173). On page load, Vite proxies GET requests for `/api/about` and `/actuator/health` to Java on port 8080. **API online** confirms the expected application name and an UP health response at the time of the check. **How it works** explains the planned spoiler policy using a hypothetical viewing history. No accounts or viewing records are created.

To check recovery, block the health request in browser developer tools, reload, unblock it and select **Retry**. Confirm the status returns to online. Use Escape to close the example dialog. The production build writes static files to `frontend/dist`. A deployed server will need to route both API paths to Spring Boot.

## Local PostgreSQL

From the repository root, check the running service and database identity.

```bash
docker compose ps
docker compose exec db psql -U postgres -d spoilerguardian -c 'SELECT current_database();'
```

The host connects to `127.0.0.1:5433`. Inside Docker, PostgreSQL listens on 5432. The `postgres` account is for local administration. The application uses the restricted `guardian_app` role. Hibernate validates mappings at startup. Flyway uses guardian_migrator to apply schema changes. Keep `.env` private. Git ignores it, but cloud sync tools may still copy it.

Use `docker compose stop db` to stop the database and repeat the start command to resume. The named volume keeps data across container replacements. PostgreSQL reads the initial password when the volume is empty. Editing `.env` alone won't change an existing database password.

## Database migrations

The first Spring Boot startup (including integration tests) applies [V1](backend/src/main/resources/db/migration/V1__create_users_table.sql). Later startups check Flyway history and apply pending versions. Add a new version for future changes. Editing an applied file can cause a checksum failure.

Inspect the database from the repository root without printing private account data.

```bash
docker compose exec db psql -U postgres -d spoilerguardian -c '\d users'
docker compose exec db psql -U postgres -d spoilerguardian -c 'SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;'
```

Usernames and emails preserve spelling and are unique ignoring case. PostgreSQL assigns IDs, defaults new accounts to USER and maintains timestamps. The application can read users and write username, email and password_hash. Role changes require separate authorization and database privileges. For deployment, run migrations separately so the web process does not need migration credentials.

## Development tools

Use JDK 21, the Maven Wrapper, Node.js 24 LTS with npm and Docker with Compose. On Windows, enable [Docker Desktop integration](https://docs.docker.com/desktop/features/wsl/) for your WSL distribution. Check the tools from a fresh terminal in that distribution.

```bash
javac --version
./backend/mvnw --version
node --version
npm --version
docker compose version
docker info --format '{{.ServerVersion}}'
```

Maven should report Java 21. The final command requires a running Docker engine.

## Planned architecture

A Java 21 and Spring Boot API will serve a React and TypeScript client. PostgreSQL will store viewing history and discussions. Flyway will manage schema changes. Redis and WebSockets will follow once access controls are tested.

The key design challenge is watching out of order. Watching episode 5 alone must leave episode 4 protected. The same access rules will apply to feeds, search, notifications and live updates.

## Contributing

Read [AGENTS.md](AGENTS.md) before making changes. Keep secrets in local configuration. Record test conditions alongside any reported performance or classification results.
