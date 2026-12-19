# SpoilerGuardian

A planned community for TV and anime fans to discover shows, track episodes and discuss what they have seen. The server will use each viewer's history to decide which discussions they can read.

## Development status

Day 1. The Java backend serves two public endpoints. PostgreSQL runs separately in Docker. Connecting Spring Boot to the database and building the React client are upcoming steps. See the [project plan](docs/PROJECT_PLAN.md) for setup steps and acceptance checks.

## Run the backend

From the repository root in WSL, use JDK 21 and the included Maven Wrapper. The first build needs internet access to download Maven 3.9.16 and dependencies. No database, Docker container or credentials are required yet.

```bash
cd backend
./mvnw verify
java -jar target/spoilerguardian-0.0.1-SNAPSHOT.jar
```

The server listens on the loopback interface. Open the links below or use curl in another terminal. Stop the process with Ctrl+C before starting a second instance on the same port.

| GET endpoint | Expected HTTP 200 response | Purpose |
| --- | --- | --- |
| [/api/about](http://127.0.0.1:8080/api/about) | `{"name":"SpoilerGuardian"}` | Return the configured public application name |
| [/actuator/health](http://127.0.0.1:8080/actuator/health) | `{"status":"UP"}` | Check application health without exposing details |

Run `./mvnw test` in backend for the HTTP integration tests. They launch Spring Boot on a random port, so the development server can stay running.

## Local PostgreSQL

Use Docker Desktop with WSL integration, Compose and OpenSSL. From the repository root, generate a local password once. Skip the first command if you already have a populated `.env`. The example file documents the required variable and leaves it blank.

```bash
(set -C; umask 077; openssl rand -hex 32 | sed 's/^/POSTGRES_PASSWORD=/' > .env)
docker compose up -d --wait db
docker compose ps
docker compose exec db psql -U postgres -d spoilerguardian -c 'SELECT current_database();'
```

The host connects to `127.0.0.1:5433`. Inside Docker, PostgreSQL listens on 5432. The `postgres` account is for local administration. Use a separate, restricted role when connecting the application. Keep `.env` private. Git ignores it, but cloud sync tools may still copy it.

Use `docker compose stop db` to stop the database and repeat the start command to resume. The named volume keeps data across container replacements. PostgreSQL reads the initial password when the volume is empty. Editing `.env` alone won't change an existing database password.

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
