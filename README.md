# SpoilerGuardian

A planned community for TV and anime fans to discover shows, track episodes and discuss what they have seen. The server will use each viewer's history to decide which discussions they can read.

## Development status

Day 3 includes authentication, TVmaze imports, show discovery and episode browsing. The landing page pairs original live-action and anime artwork in a retro orange and pink palette. React connects to Spring Boot for account registration and login. Spring Data JPA connects to PostgreSQL in Docker and Flyway creates the users table. The Java user repository saves accounts and looks them up by ID, username or email. The API supports registration, login, refresh and logout. Viewing progress and spoiler authorization are upcoming work. See the [project plan](docs/PROJECT_PLAN.md) for setup steps and acceptance checks.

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

Run `./mvnw test` in backend with the database running and both passwords exported. The tests start Spring Boot on a random port and verify HTTP responses, PostgreSQL privileges and user persistence. Repository tests roll back their rows after each test.

## Register an account

Send JSON to `POST /api/auth/register` on the backend (port 8080). This endpoint creates a local database record. It does not sign you in or issue tokens. The React sign-up form uses this endpoint.

| Field | Rules |
| --- | --- |
| username | 3–30 ASCII letters, digits or underscores |
| email | Valid email format, up to 254 characters, no whitespace |
| password | 15–128 Java string units, including spaces. All-blank values are rejected. |

Unknown fields such as role are rejected. The database assigns USER. A successful response contains only the ID and username.

| HTTP status | Example JSON |
| --- | --- |
| 201 Created | `{"id":42,"username":"Viewer42"}` |
| 400 Bad Request | `{"error":"Invalid registration details"}` |
| 409 Conflict | `{"error":"Account details unavailable"}` |

PostgreSQL resolves case-insensitive username or email conflicts in one insert. The generic conflict response can still reveal whether a combination is available. Add rate limits and review account enumeration before public deployment. Run `./mvnw -Dtest=RegistrationTests test` from backend with the database configuration above to exercise the endpoint with rolled-back test accounts.

## Login and sessions

These endpoints run on the backend. Send POST bodies as JSON. Pass the access token in the `Authorization: Bearer <accessToken>` header only on protected routes. No cookies are used.

| Method and route | Request | Successful response |
| --- | --- | --- |
| POST /api/auth/login | email and password | 200 with accessToken, refreshToken and expiresIn (seconds) |
| GET /api/auth/me | Bearer token | 200 with id, username and role |
| POST /api/auth/refresh | refreshToken only | 200 with a new pair of tokens |
| POST /api/auth/logout | Bearer token | 204, current session revoked |

Malformed input returns 400. Incorrect credentials, missing authorization on protected routes and invalid tokens return 401. Use one refresh request at a time. Replace both tokens together. Reusing a spent refresh token revokes that session, including the replacement tokens. Sign in again if a refresh response is lost.

Access JWTs last up to 10 minutes. Each login has a separate seven-day maximum session lifetime. The backend checks session status in PostgreSQL on protected requests, so logout takes effect before the JWT expires. Local development generates an in-memory signing key at startup. After restart, use a valid refresh token or sign in again. Before running multiple instances, configure managed signing keys and rotation. Expired database records still need a cleanup job.

## Run the frontend

Leave the backend running. In a second WSL terminal from the repository root, use Node 24 and npm.

```bash
cd frontend
npm ci
npm test
npm run build
npm run dev
```

Open [the local preview](http://127.0.0.1:5173). Vite forwards catalog, status and authentication requests to Java on port 8080. **API online** confirms the expected application name and an UP health response at the time of the check. **How it works** explains the planned spoiler policy using a hypothetical viewing history. The example creates no records. Signing up creates a real local account.

To check recovery, block the health request in browser developer tools, reload, unblock it and select **Retry**. Confirm the status returns to online. Use Escape to close the example dialog. The production build writes static files to `frontend/dist`. A deployed server will need to route the API and health paths to Spring Boot.

### Try the account flow

1. Select **Sign up**. Create a test account with a unique email and a password used only for local testing.
2. Log in using the prefilled email. The username in the header comes from the protected `/api/auth/me` endpoint.
3. Select the username to view the account role and log out.

The page keeps tokens in memory. It requests a new pair one minute before the standard access token expires. A failed renewal returns you to the signed-out state. Reloading or closing the tab clears local credentials but does not revoke the session on the server. Use **Log out** before leaving to revoke it. The browser displays a warning if the server cannot confirm logout.

Run `npm test` with Node 24 for the session tests. They simulate renewal failures and overlapping refresh and logout requests without a database.

## Local PostgreSQL

From the repository root, check the running service and database identity.

```bash
docker compose ps
docker compose exec db psql -U postgres -d spoilerguardian -c 'SELECT current_database();'
```

The host connects to `127.0.0.1:5433`. Inside Docker, PostgreSQL listens on 5432. The `postgres` account is for local administration. The application uses the restricted `guardian_app` role. Hibernate validates mappings at startup. Flyway uses guardian_migrator to apply schema changes. Keep `.env` private. Git ignores it, but cloud sync tools may still copy it.

Use `docker compose stop db` to stop the database and repeat the start command to resume. The named volume keeps data across container replacements. PostgreSQL reads the initial password when the volume is empty. Editing `.env` alone won't change an existing database password.

## Database migrations

The first Spring Boot startup (including integration tests) applies [V1](backend/src/main/resources/db/migration/V1__create_users_table.sql). [V2](backend/src/main/resources/db/migration/V2__create_auth_sessions.sql) adds session records and hashed refresh tokens. Later startups check Flyway history and apply pending versions. Add a new version for future changes. Editing an applied file can cause a checksum failure.

Inspect the database from the repository root without printing private account data.

```bash
docker compose exec db psql -U postgres -d spoilerguardian -c '\d users'
docker compose exec db psql -U postgres -d spoilerguardian -c 'SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;'
```

Usernames and emails preserve spelling and are unique ignoring case. PostgreSQL assigns IDs, defaults new accounts to USER and maintains timestamps. The application can read users and write username, email and password_hash. Role changes require separate authorization and database privileges. For deployment, run migrations separately so the web process does not need migration credentials.

## Watchlists and viewing progress

[V4](backend/src/main/resources/db/migration/V4__create_watchlist_and_progress.sql) stores one watchlist entry per user and show, and one watched marker per user and episode. Removing a saved show preserves watched markers. Watching episodes 1 and 3 leaves episode 2 unmarked. Local episode IDs also distinguish two seasons that each start with episode 1.

```mermaid
erDiagram
    USERS ||--o{ WATCHLIST_ENTRIES : saves
    SHOWS ||--o{ WATCHLIST_ENTRIES : appears_in
    USERS ||--o{ WATCHED_EPISODES : marks
    EPISODES ||--o{ WATCHED_EPISODES : identifies
```

The database prevents duplicate pairs and invalid references. The shared application role can read and delete rows across users, so upcoming private APIs must take the user ID from Spring Security and scope every query to that user. No viewing routes are exposed yet. Run `./mvnw -Dtest=ViewingSchemaTests test` from backend with the database setup above.

## TV catalog

[V3](backend/src/main/resources/db/migration/V3__create_tv_catalog.sql) defines the catalog. The optional demo imports [Breaking Bad](https://www.tvmaze.com/shows/169/breaking-bad) and [Black Clover](https://www.tvmaze.com/shows/31396/black-clover), including seasons and episodes. The discovery UI uses original SVG landscapes for these two series and a sunset illustration for other shows.

### Try discovery

Select **Discover shows** on the home page. Search for `clover`, open Black Clover, and choose a season. Use **Next** for more episodes. The show overview is collapsed by default and may include plot details. Its text is public. Progress-based authorization is upcoming. **Back to shows** preserves the current filter within the tab. Show links use a URL fragment such as `#show/22` with the local database ID.

### Optional browser test

With both demo shows imported, the API on port 8080 and Vite running, run these commands from `frontend` in WSL. Playwright Core stays in a temporary directory. The browser download goes to the Playwright cache. If Chromium is already installed, skip the browser download and set `CHROMIUM_PATH` to its executable.

```bash
tools_dir="$(mktemp -d)"
npm install --prefix "$tools_dir" playwright-core@1.66.1 --no-fund --no-audit
"$tools_dir/node_modules/.bin/playwright-core" install chromium
NODE_PATH="$tools_dir/node_modules" node tests/catalog.browser.cjs
```

Set `CATALOG_URL` if Vite uses a different address. This test assumes five Breaking Bad seasons, at least two Black Clover seasons and a second page of episodes in season one. It checks mobile and desktop widths, search, navigation, overview visibility, refresh and retry after a simulated HTTP 503.

### Public catalog API

All routes below read local PostgreSQL data and require no login. Start with [a title search](http://127.0.0.1:8080/api/shows?query=breaking). Use the returned local show `id` and the season `number` in subsequent requests. A fresh database has no shows until the demo import runs.

| GET route | Response |
| --- | --- |
| `/api/shows` | Page of shows with id, title, premieredOn and sourceUrl |
| `/api/shows?query=breaking` | Same fields, filtered by case-insensitive literal title substring (up to 100 characters) |
| `/api/shows/{id}` | One show with additional summary and genres |
| `/api/shows/{id}/seasons` | Page of seasons with id, number and premieredOn |
| `/api/shows/{id}/seasons/{number}/episodes` | Page of episodes with id, number and airedOn |

Lists accept `page` (zero-based, default 0) and `size` (1–100, default 20). For example, an empty response is `{"items":[],"page":0,"size":20,"hasNext":false}`. Increment page while hasNext is true. Shows sort by title then ID. Seasons and episodes sort by number, with unnumbered episodes last. Dates and episode numbers may be null. Public season and episode data excludes titles and summaries. Show descriptions are provider text and may mention plot details.

Invalid parameters return HTTP 400. A missing show or season returns 404. Existing collections without matching records return 200 with an empty items array.

### Import the demo catalog

For a live import, follow the backend setup above and replace the server launch command with this one from `backend`.

```bash
java -jar target/spoilerguardian-0.0.1-SNAPSHOT.jar --catalog.import-demo=true
```

Look for an imported or skipped message for each TVmaze ID. The server stays running. A repeat import refreshes the title, plain-text summary, premiere date, attribution URL and genre links together while preserving the local ID. Missing optional fields become null or an empty genre list. Normal startup makes no provider requests.

Each show uses three requests covering show details, seasons and [episodes including specials](https://www.tvmaze.com/api#show-episode-list). The importer stores season and episode numbers, titles and dates. It skips episode summaries. It commits each show and its children together. Missing rows in later responses are retained to preserve links to future viewing history. Conflicting parent assignments skip the show and require review.

The client uses a 3-second connection timeout and a 5-second read timeout. On HTTP 429 the running client pauses requests for at least 10 seconds or a longer numeric Retry-After delay. Failed requests leave stored shows intact. Retry manually after the delay. There is no automatic retry or public import endpoint.

Check the saved catalog from the repository root after importing.

```bash
docker compose exec db psql -U postgres -d spoilerguardian -c "
  SELECT sh.title, count(DISTINCT s.id) AS seasons, count(e.id) AS episodes
  FROM shows sh LEFT JOIN seasons s ON s.show_id = sh.id
  LEFT JOIN episodes e ON e.season_id = s.id
  GROUP BY sh.id ORDER BY sh.title;"
```

```mermaid
erDiagram
    SHOWS ||--o{ SEASONS : contains
    SEASONS ||--o{ EPISODES : contains
    SHOWS ||--o{ SHOW_GENRES : has
    GENRES ||--o{ SHOW_GENRES : describes
```

Local IDs identify records inside SpoilerGuardian. Unique TVmaze IDs distinguish shows that share a title and prevent repeat imports from creating duplicates. Episode numbers are unique within a season. Unnumbered specials can coexist because each has its own external ID. Titles, summaries and dates may be missing from episode metadata.

[TVmaze API licensing](https://www.tvmaze.com/api#licensing) requires attribution and compliance with ShareAlike for covered data. The importer retains the source URL for each show and converts HTML summaries to text with jsoup. Render summaries as text. Link to the source when displaying data, include the applicable license and identify changes. Confirm artwork permissions separately before displaying posters.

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
