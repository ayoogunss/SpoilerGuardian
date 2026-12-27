# SpoilerGuardian project plan

Build a portfolio project for Summer 2027 software engineering internships. Aim for roughly 80% engineering and 20% data or classification work. Prioritize a reliable core within the estimated 40–60 hours. Scope covers discovery, progress and community discussion. Video streaming is out of scope.

## Resume here

Day 6 merged in PR #5 and benchmarking merged in [PR #6](https://github.com/ayoogunss/SpoilerGuardian/pull/6) at `a885b96`. The student requested publication before Day 7. The active source branch is `site-deployment`. Ask separately before opening or merging its PR. Day 7 classification still awaits confirmation.

### Public browser demo

- [x] Removed the GitHub header link in Pages build `eefb7e7`. Verified the brand and episode controls on the public site at 360px and 1280px.

- [x] On 2026-12-27 published the [standalone interactive demo](https://ayoogunss.github.io/SpoilerGuardian/) on GitHub Pages from `gh-pages` commit `b04ffe3`. The demo simulates tracking with sample data and shares the React app's theme. No user accounts, API requests, real posts or persistence.
- [x] Verified the regular and demo builds, five session tests, Pages deployment success, HTTPS 200 and Chromium checks at 360px and 1280px on the public URL.
- [ ] Full application deployment still needs a Java hosting provider and PostgreSQL. Confirm costs before provisioning. Keep the real server-side authorization and WebSocket checks. Do not use the demo as an authorization layer.

### Benchmark progress

- [x] Reproduce the single-reader baseline at `fdf142c`. On 2026-12-25 the 100 deep-page requests had p50/p95/p99 of 5.421/7.470/7.751 ms with three SELECTs each. All ten denied requests returned empty 403 responses without running a feed query. See [samples and SQL plan](../tests/performance/day6-baseline.txt).
- [x] Three 20-second trials at 500 k6 VUs with separate sessions passed. Median valid reads/s was 1,739.65 with median trial p95 of 9.95 ms. All 11,850 expected denials returned empty 403 responses. See [trial summaries](../tests/performance/feed.jsonl).
- [x] Three matched trials per variant. Redis avoided 18,000 warm show queries but increased median trial p95 from 4.62 to 5.63 ms. See [benchmark notes](BENCHMARKS.md).
- [x] Ran 12 disclosure scenarios, the 33-reply delivery check and socket regression. Recorded raw data and three resume drafts in [benchmark notes](BENCHMARKS.md).

## Day 6 — live communication

- [x] 6A. Add authenticated, episode-specific WebSocket subscriptions. Check role-independent sequential progress, ticket reuse, session revocation and lost access.
- [x] 6B. Deliver post-commit refresh signals for visible posts, replies, hides, edits and reactions. Reconnect and reload the current authorized page. Verify simultaneous clients and inspect actual frames.
- [x] 6C. Add Redis for public metadata caching and event distribution. Preserve an uncached comparison. Test outages and duplicate events. Plan ticket routing and shared signing keys before multi-instance testing.
- [x] 6D. Add recipient notifications, test recovery, measure delivery to a second viewer, run regression checks and prepare the Day 6 PR.

### Day 6 checkpoint 6D

Migration 12 derives unread alerts from visible replies and parents. The immutable parent author is the single recipient. A revision-specific PostgreSQL read receipt survives Redis outages. Self-replies are excluded. Both routes require sequential access. All 13 discussion integration tests passed, including exact response shapes, foreign acknowledgements, lost access and edits.

The React discussion panel displays the newest unread alert. Closing and reopening the discussion retrieves missed alerts. Chromium verified live receipt, recipient isolation, reopening, navigation, acknowledgement and recovery after a missed edit. Five Node tests and the production build passed.

On 2026-12-25 all 99 Maven tests passed. After a JVM compiler crash on one run, verification passed with the test JVM limited to tier 1 and again with default settings on a clean WSL filesystem copy. No JVM flag changes committed. The socket, concurrency and two-server Redis outage checks passed. See [raw delivery timings and methodology](../tests/performance/README.md#day-6-notification-delivery-on-2026-12-25).

### Proposed PR into main

**Add spoiler-safe live discussions, Redis event delivery and persistent reply alerts**

- Deliver refresh IDs to authorized episode subscribers and recheck permissions on retrieval.
- Keep private data out of Redis. Cache public show details and relay updates between servers.
- Apply Flyway V12 before serving notifications. Existing eligible replies start unread. Alerts appear within episode discussions only.
- Review the tests above, including 30 sequential cross-server replies at 216.8 ms p95. No sustained-load claim. Missed Pub/Sub events require a refresh or reconnect.

### Day 6 checkpoint 6C

On 2026-12-25 Maven verify passed 96 tests. On a disposable PostgreSQL 16 cluster the uncached and cache modes counted 10 versus 1 show detail SELECTs for ten identical sequential HTTP reads, including the cold miss. Redis 8.12.2 held only the public DTO with a 60-second TTL. Invalid JSON was repaired, and stopping Redis preserved both the public response and the locked discussion denial. Active transactions bypass caching to keep uncommitted changes private. These are query counts for one show, with no latency or capacity claim.

The relay check ran two separate Java processes with a shared disposable database and Redis instance. Each client logged in and redeemed a ticket on its own server. The locked viewer was denied. Both authorized sockets received the same refresh ID after approval, with no duplicate after replay. Local delivery continued during a Redis outage. Both servers subscribed again after restart and delivered a new event. Keep the test container port fixed across restarts. Pub/Sub has no durable replay. Configure shared signing keys and ticket routing before load balancing.

### Day 6 checkpoints 6A and 6B

On 2026-12-22 Maven verify passed all 91 existing tests on Java 21 and PostgreSQL 16.16. Five Node session tests and the production build passed. Two additional end-to-end checks ran on disposable clusters. See [test commands](../tests/performance/README.md). The direct socket check confirmed matching change IDs across two authorized connections, no update to a different episode, rejection of an invalid or spent ticket and closed connections after unwatch or logout. Four Chromium accounts verified live posts, replies, likes, draft preservation and recovery after deliberately missing an edit.

The REST API supplies a short-lived ticket. A socket receives only readiness, liveness and random change IDs. Each refresh repeats the normal REST authorization. Spring publishes changes after commit. The server checks pending changes every 200 ms and keeps at most one outstanding ID per connection. This is a refresh mechanism with no durable replay. Measure approvals separately from human moderation wait time. Per-recipient database checks and a single delivery loop can limit throughput. No concurrency capacity or latency claims yet.

## Day 5 — community discussions

- [x] 5A. Episode thread schema, authenticated submissions, duplicate handling, review-gated cursor feed and response-body tests.
- [x] 5B. Owner edits with version conflict checks, moderator review and explicit episode requirements. Reject stale decisions and prevent authors from approving their own posts.
- [x] 5C. Replies, reactions and content reports. Test concurrent writes and role boundaries.
- [x] 5D. React discussion interface, sorting and verification with separate viewers and moderators.
- [x] 5E. Preserve a repeatable dataset and read workload, record query plans and query counts, and review the PR before publishing.

### Day 5 checkpoints 5C–5E

On 2026-12-22 Maven verify passed 91 tests including 10 discussion tests on Java 21 and PostgreSQL 16.16. All five session tests and the TypeScript/Vite production build passed. The additional HTTP concurrency and four-account Chromium checks run separately. See [commands, raw measurements and plans](../tests/performance/README.md).

- **5C** V11 represents comments as one level of replies. A composite foreign key requires a root in the same episode. Replies are approved independently and require a visible parent. A report applies to the version seen by the reporter. Another moderator can hide it or dismiss the report. Pre-V11 reports lack a revision and stay outside the actionable queue. During review we fixed a report queue path that could show a reply after its parent disappeared. The regression check verifies the response body.
- **5D** Discuss opens on unlocked episode rows. React supports sorting, cursor pagination, posting, editing approved messages, likes, replies and reporting. Moderators opt into queues after a warning. Refresh manually until Day 6. Chromium checked approval, reporting, replies, edit protection, keyboard dismissal, a locked account and a 320px viewport.
- **5E** Backend revision 7fdd0a7 is the reference for later tests. The final 100 sequential reads over 10,000 posts recorded 6.542 ms p95. Each allowed request used three SELECTs. Ten denied requests each used two SELECTs and returned empty 403s. Review the merge join on deep pages during the post-Day 6 measurements. No load or speedup claims yet.
- [x] Published and merged Day 5 in PR #4. Kept the feature branch and synchronized main.

### Day 5 checkpoint 5B

On 2026-12-22, `./mvnw -B -ntp verify` passed 89 backend tests, including eight DiscussionHttpTests, with zero failures, errors or skips on Java 21 and PostgreSQL 16.16. Packaging succeeded. The previous stale review failure now returns 409. These tests exercise sequential requests. Concurrent transactions still need verification in 5C.

V7 and V9 enforce independent review of the current revision. Edits and reviews lock the same post before reading the revision. The restricted application role uses a database function for locking. A new revision hides the post until it receives its own approval. Moderators and admins need sequential viewing access for the episode, and the queue excludes their own submissions. Later or uncertain spoilers stay blocked. The student chose human moderation with automated flags planned for Day 7. Until then every revision needs manual review.

V8 and V10 support initial reaction and report endpoints. In 5C add replies, test simultaneous writes, and address how moderators can act on reports for previously approved posts. The queue currently shows one report per post. In 5D warn reviewers before displaying unclassified text.

### Day 5 checkpoint 5A

On 2026-12-20 Maven verify passed 87 backend tests with no failures, errors or skips on PostgreSQL 16.16. Six new DiscussionHttpTests exercised protected reads and submissions, input validation, retry conflicts, pagination, edits and visibility. Review and edit rows are test fixtures until 5B. Next is 5B after student confirmation.

V6 uses episode_id as the single thread key, unique author/request pairs for retries and immutable revisions. The newest revision must have its own EPISODE_ONLY review. New submissions never supply their own classification. Only fixture SQL supplies review outcomes at this checkpoint. A separate discussion policy must check every referenced episode before supporting later-episode posts. The existing sequential policy gates the whole thread. Title reveals never override it.

Baseline candidate for the post-Day 6 study is GET /api/discussions/{episodeId}/posts?size=20 for an authorized viewer. Record data distribution, revision depth and the fraction of pending, blocked and approved records. Include deep cursor pages. Never disable access control for speed comparisons.

## Day 4 (complete)

- [x] 4A. Migrate and verify saved shows and watched episode markers in PostgreSQL.
- [x] 4B. Implement private watchlist APIs with authenticated owner, repeat requests and cross-user tests.
- [x] 4C. Mark and unmark individual episodes. Derive in-progress and completed views. Decide how unaired episodes and specials count.
- [x] 4D. Implement deterministic spoiler policy, explicit reveal scope, automatic unlock and denial tests for missing or uncertain classifications.
- [x] 4E. Integrate React watchlists and progress. Verify with two accounts before PR review.

### Day 4 checkpoint 4E

React shares the in-memory login session across the account controls, watchlist and episode guide. Private reads use no-store. Changing accounts unmounts the private views. The progress response includes a saved flag. The guide fetches lock and special flags for at most 20 same-season episodes in one request. Title reads recheck the policy. A reveal needs a separate confirmation, never marks progress, and clears on hide, navigation, progress update or logout. Other open sessions do not receive live changes yet.

On 2026-12-20 Maven verify passed 81 backend tests. Five Node session tests and the frontend production build passed. Chromium catalog checks passed at 1366, 375 and 320 px. Two runs of the viewing browser test used 1280 and 320 px, with two new local accounts per run. Verified skipped episodes, unlock and relock, reveal confirmation, removal preserving history, logout and account isolation. The final run also verified Space and focus retention. See README for setup. Four random test accounts remain in local PostgreSQL.

### Day 4 checkpoint 4D

The student chose B, sequential protection for everyone. Normal reads require the requested episode and every earlier regular episode in the same show, including earlier seasons. Optional specials use air dates within their own season. The rule assumes the imported catalog contains the relevant episodes. The server checks progress and loads an allowed title in one repeatable-read snapshot. Explicit POST reveals only that title for one response, with no progress change. Disable via spoilers.allow-reveal=false. Unknown target types stay locked. See README for details.

Maven verify passed on PostgreSQL with six SequentialPolicyTests and five SpoilerHttpTests covering gaps, relocking, season boundaries, optional specials, ambiguous types, two viewers, missing sessions and explicit reveals. Frontend build and three session tests passed. Day 5 must check every episode referenced by a discussion revision and deny unclassified content. Never reuse the title reveal to expose posts.

### Day 4 checkpoint 4C

The student chose option B. Track individual specials but never require them for completion. V5 stores the TVmaze type independently of numbering. Count only regular episodes with a known air date through today (UTC). New releases can reopen completed shows. Zero qualifying episodes never imply completion. Unknown types yield UNKNOWN until refreshed. Exact watched IDs remain independent of completion status. Use those IDs in 4D. See README for private routes and status definitions.

On 2026-12-20 Maven verify passed 68 backend tests, including six ProgressHttpTests. Three frontend session tests and the production build passed. The refreshed local PostgreSQL demo has 62 eligible episodes out of 63 for Breaking Bad and 182 out of 185 for Black Clover, with three specials overall and no unknown types.

### Day 4 checkpoint 4B

Private GET /api/watchlist and PUT or DELETE /api/watchlist/{showId} use the verified JWT subject. Scope all personal queries to that viewer. PostgreSQL handles duplicate saves with ON CONFLICT DO NOTHING. The list uses no-store and shares the catalog Page response. The Vite proxy forwards watchlist routes. React controls remain scheduled for 4E.

On 2026-12-20 Maven test passed 62 backend tests on PostgreSQL, including six WatchlistHttpTests covering invalid sessions, repeat operations, two-account isolation, paging, invalid inputs and logout. Frontend session tests (3) and production build passed.

### Day 4 checkpoint 4A

On 2026-12-20 Maven test passed all 56 backend tests on Java 21 and PostgreSQL 16.16, including eight transactional ViewingSchemaTests. No failures, errors or skips.

V4 keeps watchlist membership independent of watched episodes. Composite primary keys prevent duplicate pairs. Catalog references use stable local IDs. Deleting a user cascades to their markers. Removing a watchlist entry preserves progress. PostgreSQL assigns timestamps and indexes recent entries by viewer. The shared application role cannot update ownership, but must still scope reads, inserts and deletes to the authenticated viewer in the service and repository.

## Day 3 (complete)

Merged [PR #2](https://github.com/ayoogunss/SpoilerGuardian/pull/2) at `9fafa16`. The catalog history covers imports (`42fa0eb`), read APIs (`02a8b11`) and discovery (`ae9c1c1`).

- [x] 3A. Verify provider coverage and create the normalized catalog schema with PostgreSQL tests.
- [x] 3B. Build the Java TVmaze client and show persistence. Test repeat imports, sanitized plain-text summaries, missing fields, timeouts, 429 backoff and failures using fixtures.
- [x] 3C. Import seasons and episodes.
- [x] 3C continued. Expose paginated show search and details with episode navigation. Keep potentially revealing episode summaries out of public DTOs.
- [x] 3D. Build the React discovery and detail pages with attribution, permitted artwork or original fallbacks and browser checks.

### Day 3 checkpoint 3D — discovery and episode guide

React uses hash navigation, keeping the search state mounted while viewing a show. Catalog requests have a timeout, cancellation and retry. Season and episode pagination use the existing API. Original landscape art avoids third-party poster dependencies. Public show overviews are opt-in in the UI only. Enforce future viewing rules server-side. No watchlist, viewing progress or discussion features yet.

On 2026-12-20 npm test passed three session tests and npm run build passed. The optional tests/catalog.browser.cjs passed in Chromium at 1366, 375 and 320 px through Vite on port 5189 using local PostgreSQL demo data. Verified search, no matches, overview expansion, season change, episode paging, navigation, reload, layout width and retry after a simulated 503. Backend unchanged since 3C. See README for repeat steps.

### Day 3 checkpoint 3C — catalog API

Public GET routes use CatalogController, CatalogService, CatalogRepository and explicit CatalogViews records. See README for paths and response fields. Season and episode responses omit titles and summaries. Show detail includes the provider overview, which can reveal plot details. Consider making that text opt-in in the UI. Pagination fetches one extra row for hasNext. Offset pagination and literal substring search are simple for the small local catalog. Revisit with measurements before scaling.

On 2026-12-20 Maven verify passed 48 backend tests, including eight new catalog HTTP tests with Spring Security and PostgreSQL. Three frontend session tests and npm run build passed. A live check through Vite on port 5189 and the packaged backend on port 8080 verified browse, search, details, seasons and 15 episode pages. Breaking Bad returned 63 distinct episode IDs and Black Clover 185. Every episode had only id, number and airedOn. Temporary servers stopped.

### Day 3 checkpoint 3C — imports

On 2026-12-20, Maven verify passed 40 backend tests with no failures, errors or skips. Ran the packaged demo twice against TVmaze and local PostgreSQL. Both runs returned the same counts and matching checksums of local and external season and episode IDs. Breaking Bad had 5 seasons and 63 episode records (1 unnumbered). Black Clover had 2 seasons and 185 records (2 unnumbered). No episode summaries were stored. These are provider snapshot counts including specials.

Fetch all three responses before writing. ShowService checks season membership and duplicate source IDs. ShowRepository maps season numbers to local keys and batches episode upserts in the same transaction as the show. Skip conflicting parent changes and retain missing rows pending review. Titles can also reveal plot details. Decide what to expose before implementing the public read API.

### Day 3 checkpoint 3B

On 2026-12-20, Maven test passed 36 backend tests with zero failures, errors or skips on Java 21 and PostgreSQL 16.16. Five new client tests use simulated HTTP responses and two import tests use rolled-back database writes. Live demo verified on 2026-12-20. Started with neither demo show present, ran the packaged application twice with --catalog.import-demo=true on a random port, and queried PostgreSQL after each run. Both runs returned exactly two matching shows with the same local IDs, premiere dates, summary lengths and three distinct genres each. The demo rows remain in the local database.

The opt-in `--catalog.import-demo=true` startup runner requests TVmaze shows 169 and 31396. No public route triggers outbound traffic. RestClient reads a provider-specific record, ShowService normalizes genres and extracts summary text with jsoup 1.24.1, and ShowRepository uses JdbcTemplate for PostgreSQL's ON CONFLICT and RETURNING. This avoids a race between checking for an existing show and creating it. The database transaction covers only the show and genre writes. JPA remains in use for accounts.

Timeouts and provider errors skip the failed show. The single-process client serializes requests and enforces a cooldown on 429. Retry manually. For larger imports revisit batching, retries and rate limits across instances. Keep provider text escaped in React. See README for demo commands.

### Day 3 checkpoint 3A

V3 adds shows, seasons, episodes, genres and show_genres. Local IDs stay stable for future viewing records. TVmaze IDs prevent duplicate imports. This is a single-provider design. Revisit source mapping if a second provider is added. The lowercase title index supports ordered browsing. Measure the actual search query before adding additional indexes.

On 2026-12-19 Maven test passed 29 backend tests, including six transactional catalog tests. The previous frontend run passed three tests. A separate read-only check of TVmaze returned Black Clover (31396) and Breaking Bad (169). No persistent imports or catalog routes yet. See README for provider and artwork requirements.

## Day 2 (complete)

Authentication merged through [PR #1](https://github.com/ayoogunss/SpoilerGuardian/pull/1).

- [x] Create and switch to `authentication`.
- [x] 2A. Map the V1 users table and verify repository operations on PostgreSQL.
- [x] 2B. Implement registration DTOs. Validate inputs, hash passwords, handle duplicate registrations and test POST /api/auth/register.
- [x] 2C. Implement login, Spring Security, protected routes and JWT lifecycle. Test expiry, refresh rotation, revocation and authorization.
- [x] 2D. Connect registration and login to React. Verify the complete flow and document the API.
- [x] Review the Day 2 changes and rerun the backend tests, frontend tests and production build.

### Day 2 checkpoint 2D

Account UI complete. Day 2 regression check passed 23 Maven tests, three Node tests and the frontend production build.

React uses native dialogs, a protected profile lookup and in-memory credentials. Reload requires login. The client rotates tokens before expiry and waits for any pending refresh before logout. Vite proxies the five auth routes. A lost refresh response ends the browser session without retrying the spent token.

On 2026-12-19 npm run build and three Node session tests passed. The prior backend run passed 23 Maven tests. A temporary Chromium check used the packaged JAR and a disposable PostgreSQL 16 cluster. It verified client validation, password visibility, signup, invalid and valid login, profile, automatic renewal using a fast-forwarded browser clock, logout, duplicate signup, reload and empty browser storage. Fixed a 1px header overflow and verified 320px and 390px layouts. The browser check is separate from the repeatable test count.

### Day 2 checkpoint 2C

Backend authentication verified on the local authentication branch. V2 adds user-owned sessions and refresh token digests. SecurityConfig uses an explicit route allowlist. Unauthenticated /actuator/env now returns 401. Ten-minute HS256 JWTs identify the account and session. Each authenticated request checks PostgreSQL for revocation. Seven-day sessions use 32-byte random refresh tokens stored only as SHA-256 digests. A row lock serializes rotation per session. Reuse revokes the whole session. Logout affects only the current session.

On 2026-12-19, Maven verify passed 23 tests including six new login and token tests. A separate one-off check ran the packaged JAR and a temporary PostgreSQL 16 cluster on loopback with both migrations. Two simultaneous identical signups yielded 201 and 409. After login and a successful /me, two simultaneous requests with one refresh token yielded 200 and 401. The replacement access and refresh tokens both failed with 401 after replay. This was a functional check, not a load benchmark.

Local signing key is ephemeral per process. Before deployment, plan managed keys, expired session cleanup and abuse protection. Revisit CSRF if introducing cookie credentials. Test role policies when privileged routes are added.

### Day 2 checkpoint 2B

Registration complete locally. The README documents POST /api/auth/register. The endpoint accepts only username, email and password and returns ID and username. Jackson rejects unknown request properties globally. Spring Security Crypto encodes passwords with a versioned PBKDF2-HMAC-SHA256 configuration (600,000 iterations and 16-byte random salt). Use the same PasswordEncoder.matches for login. PostgreSQL INSERT ON CONFLICT DO NOTHING RETURNING id handles both unique indexes after hashing, keeping password work outside the database transaction.

Maven verify passed 17 tests on 2026-12-19. Five new MockMvc tests use PostgreSQL and rolled-back transactions. Initial valid-case fixtures had UUID hyphens, corrected before the passing run. Duplicate attempts tested sequentially. Rate limits, account enumeration review and credential checks for compromised passwords remain before public rollout.

### Day 2 checkpoint 2A

2026-12-19. Maven Wrapper verify passed 12 tests (3 HTTP, 5 PostgreSQL access and constraints, 4 new user tests). Flyway validated V1 without changes. The User entity reads database-generated ID, role and timestamps. UserRepository queries match the lower-case indexes. Tests verify generated fields, mixed-case lookups, empty results and password hash omission from JSON.

## Day 1 (complete)

Check port 8080 before starting a second backend. Use the existing SpoilerFree workspace as the monorepo root. The public repository and application name are SpoilerGuardian. The original WSL tool installation path stays unchanged.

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

React and React DOM 19.3.1, TypeScript 7.1.2, Vite 8.4.4 and plugin-react 6.3.1 with Node 24.24.0 and npm 11.21.3. The frontend lockfile pins resolved versions. Follow README for startup. The original Day 1 Vite proxy exposed the two public routes. Day 2 added authentication routes. Deployments need equivalent routing. The split banner uses original generated live-action and anime artwork, with a retro orange and pink theme and locally bundled Barlow Condensed. Vite polls for edits on the Windows C drive under WSL after native file events missed a layout update. Rechecked banner decoding and screenshots on mobile and desktop. No spoiler policy is implemented in the browser.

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

- React and TypeScript client → REST controllers → domain services and access policies → Spring Data JPA → PostgreSQL. Optional Redis caches public show details and distributes safe refresh signals.
- Packages under com.spoilerguardian cover auth, user, show, episode, watchlist, progress, discussion, spoiler, notification, processing, config and exception. Create each when needed.
- A show has seasons and each season has episodes. Users link to shows through unique watchlist entries and to episodes through unique watched records. Explicit episode membership handles gaps across seasons without assuming a highest watched number.
- Episodes own discussions. Users author posts and comments. Reactions link users to content with uniqueness constraints. Reports and reply notifications reference content revisions. Add classification jobs tied to revisions. Use foreign keys, checks and query-driven indexes. Document final cardinality in the ERD.
- Require all relevant episodes watched or explicitly revealed by that viewer. Deny uncertain classifications. Decide reveal lifetime and prerequisites before coding. Edits invalidate prior classification. Keep the policy independent of classifier confidence. Prefer safe WebSocket references followed by authorized reads.

## Later phases

- [x] 2. Spring Security, hashed passwords, JWT expiry, refresh rotation and revocation, protected routes and current account lookup. Test invalid and expired tokens.
- [ ] Follow-up: editable profiles, account settings and authorization tests for future privileged routes.
- [x] 3. User and catalog models, permitted TV and anime metadata and original artwork, attribution, search, show details, genres, dates, seasons and episodes. Handle missing data, rate limits and outages. Test APIs.
- [x] 4. Private watchlists, individual watched records, completed and in-progress views, configurable spoiler policy, explicit reveals and automatic unlock. Test gaps, season boundaries, unwatched episodes and cross-user access.
- [x] 5. Episode threads, post edits, comments, reactions, reports, moderation, sorting and pagination. Test duplicate writes, races, later spoilers on edits and leaks in REST, search and feeds.
- [x] 6. Authenticated WebSockets, reconnect, live comments and notifications. Test simultaneous viewers, unauthorized subscriptions, cached responses and Redis outages.
- [x] After Day 6. Run the SWE measurement checkpoint below and draft three evidence-backed resume bullets before starting Day 7.
- [ ] 7. Async baseline classifier with episode evidence, confidence, job states, timeouts, retries and failure tests. Evaluate labeled examples and document blind spots before considering Python or AI.
- [ ] 8. Structured logs, health checks and failure handling. Repeat the post-Day 6 benchmarks after classifier integration and check for regressions.
- [ ] 9. Finalize Dockerfiles, Compose and GitHub Actions CI/CD. Assess AWS cost and feasibility before deployment. Verify end to end, document REST, ERD and architecture diagrams, prepare demo, interview notes and three evidence-based resume bullets.

Build the dark, original, responsive interface alongside each feature, including home, discovery, search, details, watchlist, progress, protected threads, notifications and settings. Follow AGENTS.md for coding and testing conventions.

## SWE measurement checkpoint after Day 6

- [x] During Day 5, preserve a working pre-optimization revision, a deterministic discussion dataset and a representative paginated request. Include a mix of allowed and locked content. Capture SQL query counts and plans for the slow path.
- [x] During Day 6, preserve a way to compare cached and uncached public reads. Add event IDs and measure from post submission to receipt on an authorized second client. Track disconnects, missing events, duplicates and recovery separately.
- [x] After Day 6, seed at least 10,000 synthetic posts and ramp toward 500 simulated users. Use k6 or JMeter. Record sustained successful requests per second, p50/p95/p99 latency, error rate and achieved concurrency. Count active WebSocket connections separately. Report the highest stable load actually observed.
- [x] Run at least three matched trials per variant. Keep hardware, dataset, warmup, duration, request mix, load and authorization rules fixed. Change one optimization at a time. Save raw results, commands, commit IDs and a short explanation of each bottleneck. Compare median trial p95 values and report variability.
- [x] Verify allowed delivery and denied delivery with distinct marker text across REST, edits, search, cache, notifications and sockets where implemented. Count unique scenarios, attempts and unexpected disclosures separately. Keep all authorization checks enabled under load.
- [x] Draft three concise bullets covering database/API performance, real-time delivery and access control. Each should connect an engineering decision to a measured result, identify simulated workloads and link to reproducible evidence in interview notes. If a target is missed, use the observed result or choose a stronger supported finding.

## Measurement checklist

Targets only. See checkpoint results above for tests. See the Day 5 single-reader baseline. Short k6 load trials and matched cached trials are recorded in [benchmark notes](BENCHMARKS.md). Long-duration production capacity remains untested. Aim for 30+ meaningful tests, zero unauthorized disclosures in defined tests, 10,000+ synthetic posts, 500 simulated concurrent users, cached API p95 below 200 ms and classification F1 of at least 0.85 if supported by suitable data. Record commands, revision, hardware, versions, dataset sizes, workload, warmup, duration, error rates, percentiles and before/after results. Report precision, recall and F1 on held-out labels.
