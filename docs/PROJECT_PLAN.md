# SpoilerGuardian project plan

Build a portfolio project for Summer 2027 software engineering internships. Aim for roughly 80% engineering and 20% data or classification work. Prioritize a reliable core within the estimated 40–60 hours. Scope covers discovery, progress and community discussion. Video streaming is out of scope.

## Resume here

Day 1 complete. Wait for confirmation before starting Day 2 authentication. Check port 8080 before starting a second backend. Use the existing SpoilerFree workspace as the monorepo root. The public repository and application name are SpoilerGuardian. The original WSL tool installation path stays unchanged.

- [x] Inspect the empty VS Code workspace and initialize Git on main.
- [x] Check tool availability and document the project conventions.
- [x] Install and verify JDK 21, Maven and Node 24 LTS.
- [x] Install Docker Desktop for the Windows user and verify Windows CLI and Compose versions.
- [x] Verify Docker engine and Compose in Ubuntu with docker info, docker compose version and a disposable hello-world container.
- [x] Generate backend with Maven Wrapper and Spring Boot. Verify compilation, tests and HTTP health.
- [x] Configure local PostgreSQL with Compose, a health check, ignored local credentials and .env.example.
- [x] Configure restricted application access and Spring Data JPA.
- [x] Configure Flyway with separate schema permissions. Verify V1 on empty schema and on restart.
- [x] Scaffold React and TypeScript with Vite. Verify production build and a browser request to backend health.
- [x] Document exact versions, commands and results before closing Day 1.

### Checkpoint 5 frontend verification

React and React DOM 19.3.1, TypeScript 7.1.2, Vite 8.4.4 and plugin-react 6.3.1 with Node 24.24.0 and npm 11.21.3. The frontend lockfile pins resolved versions. Follow README for startup. The same-origin Vite proxy exposes only the two public routes during development. Deployments need equivalent routing. The split banner uses original generated live-action and anime artwork, with a retro orange and pink theme and locally bundled Barlow Condensed. Vite polls for edits on the Windows C drive under WSL after native file events missed a layout update. Rechecked banner decoding and screenshots on mobile and desktop. No spoiler policy is implemented in the browser.

On 2026-12-19, npm run build passed strict TypeScript checks and bundled the app. A temporary Playwright script in WSL Chromium verified HTTP 200 from both proxied routes, the dialog and horizontal fit at 1440, 1024, 390 and 320 pixels, keyboard dismissal, and recovery after a simulated health 503. These manual-session checks are outside the eight committed backend tests.

### Checkpoint 4 database setup

PostgreSQL 16.16 (official bookworm image) runs in Compose service db with a named volume. The host uses 127.0.0.1:5433 to avoid the existing PostgreSQL cluster on 5432. Compose v5.8.1 validated the configuration and rejected an empty password. Docker reported healthy. SQL over TCP from WSL and inside the container returned spoilerguardian. Invalid TCP password rejected. Zero public tables before migrations. Local postgres is the bootstrap administrator. See README for commands.

Checkpoint 4B adds Spring Data JPA with PostgreSQL JDBC 42.7.15. Use scripts/setup-db.sh and export APP_DB_PASSWORD and MIGRATION_DB_PASSWORD from the ignored .env. Hibernate validates mappings and open-in-view is off. No JPA entities yet. Flyway owns the tables it creates. Never pass the postgres administrator password to the API.

Verified two consecutive setup runs. All four integration tests passed against PostgreSQL, including the JPA check for guardian_app identity, administrator flags and database/public schema creation permissions. The initial packaging attempt failed replacing the existing JAR on the Windows mount after the tests passed. Stopping the previous server and running `./mvnw clean verify` succeeded. Both live endpoints returned 200 and pg_stat_activity showed 10 JDBC connections as guardian_app.

Checkpoint 4C verified Flyway 12.11.0 on PostgreSQL 16.16. V1 creates users with case-insensitive username and email uniqueness, default USER role and a timestamp trigger. Only guardian_migrator can create tables among the two logins. The local backend receives both credentials. Separate migration execution from the web process before deployment. Future migrations must use new versions.

On 2026-12-19, clean verify passed 8 tests (3 HTTP, 5 database). V1 applied once to an empty public schema. Startup of the packaged JAR validated and skipped V1. Confirmed one successful history row, zero users after test rollbacks and HTTP 200 health.

### Checkpoint 3 verification

Java 21, Spring Boot 4.2.1, Maven Wrapper 3.3.4 with Maven 3.9.16. Use Boot-managed JUnit Jupiter 6.1.3 in place of the initially proposed JUnit 5 to keep the test dependencies aligned. Spring MVC handles the public about route with a record DTO. Actuator provides health. Bind to loopback for local development and revisit binding when containerizing.

The first run found an unexpected groups field. Disabled separate probe groups locally to keep the health response minimal. Revisit probes for deployment. From backend, `./mvnw verify` passed all three HTTP integration tests. Live checks against the executable JAR confirmed GET /api/about and /actuator/health returned 200 and /actuator/env returned 404. Java 21 warned about dynamic agent loading in tests. Review Mockito agent setup before adding mocks.

### Checkpoint 2 verification

Installed checksum-verified Temurin JDK 21.0.13.1, Maven 3.9.16, Node 24.24.0 and bundled npm 11.21.3 in ~/.local/opt/spoilershield. Updated ~/.profile and ~/.bashrc for this WSL user. Older shells used Node 20 and lacked javac until reloading the profile. In noninteractive sessions run `source ~/.profile` first if needed. A temporary Java 21 compile and run, offline Maven validation and Node major version assertion passed. No application generated.

WinGet had no matching per-user installer. Verified the official Windows installer signature and installed Docker Desktop 4.103.0 per user. Windows CLI 29.10.2 and Compose 5.8.1 verified. Windows engine 29.10.2 pulled and ran hello-world after adding the Docker bin directory to the temporary PowerShell PATH for the credential helper. Ubuntu verified engine 29.10.2, ran hello-world with --rm and validated a temporary Compose configuration with v5.8.1. The existing VS Code session lacked the newly assigned docker group, so verification used sg docker. Use a fresh login session or newgrp docker in older terminals.

### Initial environment audit

Ubuntu 24.04.3 LTS on WSL2 x86_64, Windows OneDrive mount. Git 2.43.0. OpenJDK runtime 21.0.13.1 with no javac or mvn in WSL. Windows Java 25 is separate. Node 20.19.6 and npm 10.8.2. Docker CLI, Compose and local Docker socket unavailable. PostgreSQL 16.16 client installed, local cluster down, no response on port 5432. Leave existing cluster untouched.

Java 21 meets [Spring Boot requirements](https://docs.spring.io/spring-boot/system-requirements.html). Prefer a checked-in Maven Wrapper for repeatable builds. Node 20 meets the [Vite minimum](https://vite.dev/guide/) but is [end of life](https://nodejs.org/en/about/previous-releases). Prefer Node 24 LTS. Consider [Docker Desktop WSL integration](https://docs.docker.com/desktop/features/wsl/). Recheck stable versions and test framework compatibility before generating files. No dependencies pinned yet.

## Architecture and decisions

Use one Spring Boot process so progress, authorization and discussion writes can share transactions. Keep background jobs in-process initially. Split a worker only if load or isolation warrants it.

- React and TypeScript client → REST controllers → domain services and access policies → Spring Data JPA → PostgreSQL. Add Redis for public metadata and real-time event distribution later.
- Packages under com.spoilerguardian cover auth, user, show, episode, watchlist, progress, discussion, spoiler, notification, processing, config and exception. Create each when needed.
- A show has seasons and each season has episodes. Users link to shows through unique watchlist entries and to episodes through unique watched records. Explicit episode membership handles gaps across seasons without assuming a highest watched number.
- Episodes own discussions. Users author posts and comments. Reactions link users to content with uniqueness constraints. Add reports, recipient notifications and classification jobs tied to content revisions. Use foreign keys, checks and query-driven indexes. Document final cardinality in the ERD.
- Require all relevant episodes watched or explicitly revealed by that viewer. Deny uncertain classifications. Decide reveal lifetime and prerequisites before coding. Edits invalidate prior classification. Keep the policy independent of classifier confidence. Prefer safe WebSocket references followed by authorized reads.

## Later phases

- [ ] 2. Spring Security, hashed passwords, JWT expiry, refresh rotation and revocation, roles, protected routes, profiles and settings. Test invalid and expired tokens.
- [ ] 3. User and catalog models, permitted TV and anime metadata and artwork, attribution, search, show details, genres, dates, seasons and episodes. Handle missing data, rate limits and outages. Test APIs.
- [ ] 4. Private watchlists, individual watched records, completed and in-progress views, configurable spoiler policy, explicit reveals and automatic unlock. Test gaps, season boundaries, unwatched episodes and cross-user access.
- [ ] 5. Episode threads, post edits, comments, reactions, reports, moderation, sorting and pagination. Test duplicate writes, races, later spoilers on edits and leaks in REST, search and feeds.
- [ ] 6. Authenticated WebSockets, reconnect, live comments and notifications. Test simultaneous viewers, unauthorized subscriptions, cached responses and Redis outages.
- [ ] 7. Async baseline classifier with episode evidence, confidence, job states, timeouts, retries and failure tests. Evaluate labeled examples and document blind spots before considering Python or AI.
- [ ] 8. Structured logs, health checks and failure handling. Seed synthetic posts, benchmark with k6 or JMeter, compare indexing and caching changes under identical conditions.
- [ ] 9. Finalize Dockerfiles, Compose and GitHub Actions CI/CD. Assess AWS cost and feasibility before deployment. Verify end to end, document REST, ERD and architecture diagrams, prepare demo, interview notes and three evidence-based resume bullets.

Build the dark, original, responsive interface alongside each feature, including home, discovery, search, details, watchlist, progress, protected threads, notifications and settings. Follow AGENTS.md for coding and testing conventions.

## Measurement checklist

Targets only. No application tests or benchmarks have run. Aim for 30+ meaningful tests, zero unauthorized disclosures in defined tests, 10,000+ synthetic posts, 500 simulated concurrent users, cached API p95 below 200 ms and classification F1 of at least 0.85 if supported by suitable data. Record commands, revision, hardware, versions, dataset sizes, workload, warmup, duration, error rates, percentiles and before/after results. Report precision, recall and F1 on held-out labels.
