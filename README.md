# SpoilerGuardian

A community project for TV and anime fans to discover shows, track episodes and discuss what they have seen. The server checks viewing history before returning discussion content.

[Try the interactive browser demo](https://ayoogunss.github.io/SpoilerGuardian/)

Mark episode 3 watched to unlock the discussions for episodes 3 and 4. The GitHub Pages demo uses fictional shows and in-memory sample posts. Refreshing resets progress. The full application below uses Spring Boot for authentication, server-side episode checks, persistent watch history and live discussions.

## Development status

Day 6 adds live updates for moderated episode discussions. React and TypeScript connect to a Java 21 Spring Boot API backed by PostgreSQL. Sign in to track individual episodes and unlock discussions. Moderators review each version before publication. Open **Discuss** on an unlocked episode. **Live** indicates an active subscription. **Refresh** remains available during reconnects.

Local k6 trials exercised 500 authenticated virtual users against 10,000 posts. See [benchmark results, raw data and limitations](docs/BENCHMARKS.md).

See the [project plan](docs/PROJECT_PLAN.md) and [reproducible discussion baseline](tests/performance/README.md).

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

## Optional public show cache

Docker Compose provides Redis 8.12.2 on loopback port 6380. Start the service at the repository root, then run the packaged backend with the same database environment as above.

```bash
docker compose up -d --wait redis
docker compose exec redis redis-cli ping
java -jar backend/target/spoilerguardian-0.0.1-SNAPSHOT.jar --guardian.redis.cache=true
```

[Spring Boot manages the Redis client](https://docs.spring.io/spring-boot/reference/data/nosql.html#data.nosql.redis). The cache is off by default. When enabled, GET /api/shows/{id} looks up the public details DTO under `guardian:v1:show:{id}`. On a miss it reads PostgreSQL and stores JSON for 60 seconds. Committed imports attempt eviction. A concurrent fill or failed eviction can leave old public metadata until expiry. Use a dedicated Redis instance per environment. The cache is disposable and has a 64 MB eviction limit.

Private APIs, episode titles, progress, feeds and access decisions bypass the cache. With Redis unavailable, public details fall back to PostgreSQL. The health endpoint tracks required dependencies, so check optional Redis separately with PING. See the [cache comparison](tests/performance/README.md).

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

Open [the local preview](http://127.0.0.1:5173). Vite forwards catalog, watchlist, progress, spoiler, discussion, moderation, status and authentication requests to Java on port 8080. **API online** confirms the expected application name and an UP health response at the time of the check. **How it works** explains the planned spoiler policy using a hypothetical viewing history. The example creates no records. Signing up creates a real local account.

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

The database prevents duplicate pairs and invalid references. The shared application role can read and delete rows across users. Every watchlist query that touches personal data scopes it to the user ID from the validated JWT.

### Private watchlist API

Send `Authorization: Bearer <accessToken>` on each request. Use a local show ID from `GET /api/shows`. No user ID or request body is needed. Client-supplied owner fields have no effect.

| Request | Result |
| --- | --- |
| GET /api/watchlist?page=0&size=20 | 200 with items, page, size and hasNext. Each item contains id (local show ID), title, premieredOn, sourceUrl and addedAt. |
| PUT /api/watchlist/{showId} | 204 for a new or existing entry. Saving again preserves addedAt. An unknown show returns 404. |
| DELETE /api/watchlist/{showId} | 204 even if the entry was absent. Viewing history is unchanged. |

Lists use newest first, breaking timestamp ties by descending show ID. Pages start at 0 and sizes range from 1 to 100. List responses use `Cache-Control: no-store`. Invalid IDs or paging values return 400. Missing, invalid or revoked credentials return 401.

Run `./mvnw -Dtest=ViewingSchemaTests,WatchlistHttpTests test` from backend with the database setup above.

### Try the viewing flow

1. Log in, open Breaking Bad from Discover shows, then select **Add to watchlist**.
2. Mark episode 2 first. Both titles stay locked. **Locked · Reveal** asks for confirmation before requesting a single title. Choose **Keep locked** to cancel.
3. Mark episode 1. The first two titles now offer **Show title**. Uncheck episode 1 and both titles lock again. Progress changes clear displayed titles.
4. Open **Watchlist** in the header. Remove the show, then switch to **Viewing history**. The episode markers remain. Sign out to clear private views.

The browser keeps session credentials in memory. Reloading requires signing in again. Saved shows and watched episodes persist in PostgreSQL.

### Private progress API

Use the same bearer token as the watchlist. Show and episode IDs are local catalog IDs. All progress reads use `Cache-Control: no-store`.

| Request | Result |
| --- | --- |
| PUT /api/progress/episodes/{id} | 204 marks the episode watched, including a special. Unknown episode returns 404. |
| DELETE /api/progress/episodes/{id} | 204 removes the marker if present. Both writes are safe to repeat. |
| GET /api/progress/shows/{id} | 200 with summary, watchedEpisodeIds and the viewer’s saved flag, or 404 for an unknown show. |
| GET /api/progress/shows?page=0&size=20 | Alphabetical page of summaries for shows with at least one marker. Same page limits as watchlists. |

A summary contains showId, title, watchedRegular, totalRegular and status. Only regular episodes with an air date on or before today in UTC count. Specials, undated episodes and future episodes can be marked separately. None increase either count. A show with no eligible watched episodes is NOT_STARTED, even if a special is marked. Some eligible episodes watched means IN_PROGRESS. All eligible episodes watched means COMPLETED if at least one qualifies. New releases can change this on the next read. Completion never grants spoiler access by itself.

[V5](backend/src/main/resources/db/migration/V5__store_episode_type.sql) stores TVmaze episode types. Run the demo import again after upgrading from V4 to populate older rows. Any missing or unsupported type makes the show status UNKNOWN until refreshed. Run `./mvnw -Dtest=ProgressHttpTests test` with the database configuration above.

### Sequential spoiler protection

For normal access, a viewer must have marked the requested episode and every earlier regular episode in the imported catalog as watched. Order uses season number then episode number, independent of when the viewer recorded each marker. Watching 1, 2 and 4 leaves both 3 and 4 locked. Filling the gap unlocks 4 on the next request. Removing the marker locks it again. The rule depends on catalog completeness and cannot detect episodes absent from the provider.

Specials never block regular episodes. To read a special normally, watch it and all regular episodes from earlier seasons and through its air date in the same season. A missing date makes the check conservative. Only known later dates can be skipped within that season.

| Authenticated request | Behavior |
| --- | --- |
| GET /api/spoilers/episodes/{id}/access?ids=1,2 | Return id, unlocked and special flags for up to 20 requested episode IDs in the anchor episode’s season. No titles are included. |
| GET /api/spoilers/episodes/{id} | Return the local episode ID and nullable title only when sequential access passes. |
| POST /api/spoilers/episodes/{id}/reveal | Explicitly reveal this title in this response only. No request body, saved permission or progress change. |

Use the local episode ID and bearer token. All three routes require a valid session (401 otherwise). Unknown target or anchor IDs return 404. A denied title request returns 403 with an empty body. Each title request rechecks the policy independently of the page flags. Success uses Cache-Control no-store. Unknown target types and unnumbered regular targets stay locked even on reveal. Start with `--spoilers.allow-reveal=false` to disable one-time reveals. Query parameters cannot request a reveal on GET.

The public episode list omits all titles and summaries. Title reveals have no effect on discussion access. Run `./mvnw -Dtest=SequentialPolicyTests,SpoilerHttpTests test` in backend with the database setup above.

## Episode discussions

[V6](backend/src/main/resources/db/migration/V6__episode_discussions.sql) creates one thread per local episode when its first post is submitted. Use the backend on port 8080 with a bearer token. Discussion operations require the viewer to have watched the target and all preceding regular episodes. A one-time title reveal does not count.

| Route | Behavior |
| --- | --- |
| GET /api/discussions/{episodeId}/notifications | Up to ten unread approved replies to your posts, highest reply ID first. Each item contains only parentId, replyId and revision. |
| PUT /api/discussions/{episodeId}/notifications/{replyId}/{revision}/read | Mark your visible reply alert read. Returns 204 even for stale, foreign or repeated IDs. |
| POST /api/discussions/{episodeId}/posts | Accept a pending post. Return 202 with only the post ID. |
| GET /api/discussions/{episodeId}/posts?size=20 | Return a newest-first page of approved posts and nextBefore. |

Example POST body

```json
{"requestId":"1f976e04-01d4-4994-847b-7569c51a9e62","body":"What did you think of the opening music?"}
```

To reply, include a numeric `parentId` identifying a visible top-level post in the same episode. [V11](backend/src/main/resources/db/migration/V11__replies_and_report_decisions.sql) enforces the relationship. Replies share the same revision and review rules. A hidden parent hides its replies. Reapproving the parent restores independently approved replies.

Generate a new UUID for each intended post. Retry with the same UUID, episode, parent and text to get the same ID. Reusing a key for different input returns 409. The body must contain non-whitespace text and fit within 4,000 Java string units. The server takes the author from the authenticated session. Requests with extra fields are rejected.

GET accepts size 1–100. Omit parentId for top-level posts or supply it for replies. Choose sort=NEWEST (default) or sort=OLDEST. Pass the last page’s nextBefore as the exclusive before parameter, keeping the same sort and parent. The cursor selects smaller IDs for NEWEST and larger IDs for OLDEST. A null nextBefore means there are no more results. Each visible item contains id, author, body, createdAt, revision, mine, reactions and myReaction. Missing login, locked episode and unknown episode return 401, 403 and 404 respectively.

### Edits and moderation

Every post starts at revision 1. An owner can send `PUT /api/discussions/{episodeId}/posts/{postId}` with `{"expectedRevision":1,"body":"Updated text"}`. Save the returned revision for the next edit. A stale edit returns 409. Every edit hides the post from the feed until the new text is approved.

Moderators and admins must meet the same viewing requirements as readers. Use the following routes with a bearer token. Both lists support size and before as above. Open the queues deliberately because unreviewed text and reports may mention future events.

| Route | Behavior |
| --- | --- |
| GET /api/moderation/pending?episodeId=42 | Latest undecided revisions for this episode, excluding the reviewer's own posts. Returns postId, revision and body per item. |
| POST /api/moderation/posts/{postId}/review | Send `{"revision":1,"decision":"EPISODE_ONLY"}` for text safe through that episode. Choose BLOCKED for later events or uncertainty. |
| GET /api/moderation/reports?episodeId=42 | Return unresolved reports for current visible revisions, newest report ID first. Excludes the moderator’s own reports and posts. |
| POST /api/moderation/reports/{reportId}/resolve | Send `{"postId":17,"revision":1,"decision":"HIDE"}` to remove that revision from feeds or DISMISS to close the report. Returns 204, or 409 for a stale decision. |

Approval applies only to the exact revision reviewed. Repeating the same current decision by the same reviewer succeeds. Conflicting or stale decisions return 409. Self-review, insufficient progress and missing moderator privileges return 403. A reviewer can misclassify a spoiler. Automated flagging is planned for Day 7.

For visible posts, append `/{postId}/reaction` to the thread's posts URL and PUT `{"reaction":"LIKE"}` or DELETE to clear. Choices are LIKE, LOVE, LAUGH and THOUGHTFUL. POST to `/{postId}/report` with `{"revision":1,"reason":"SPOILER","details":"References a later episode"}`. Other reasons are HARASSMENT, SPAM and OTHER. Details are optional up to 1,000 characters. Each viewer has one reaction per post and one report per revision. Reports alone do not change visibility. Legacy reports without a revision are retained outside the actionable queue.

### Try a discussion

1. Sign in and watch the first regular episode in a show. Select **Discuss**, write a post and submit it for review.
2. In a separate browser profile, sign in as a moderator who has watched that episode. Select **Discuss → Moderate → Review pending** and approve the post if it is safe. For a first local moderator, register a dedicated account, then use the local administrator connection below with its exact username. Sign in again to update the controls.
3. Watch the approved post appear in the first thread. Try **Replies**, like a message, or edit your post. The edited version must be reviewed again.

```bash
docker compose exec db psql -U postgres -d spoilerguardian
```

```sql
UPDATE users SET role='MODERATOR' WHERE username='ReplaceWithLocalModerator' AND role='USER';
```

The [browser check](tests/performance/README.md) uses disposable accounts instead of promoting a development account.

Run `./mvnw -Dtest=DiscussionHttpTests test` with the backend database setup. The tests create a temporary moderator with the migration login and remove it after each rollback. API requests use the restricted application login.

```mermaid
erDiagram
    EPISODES ||--o| DISCUSSIONS : hosts
    DISCUSSIONS ||--o{ POSTS : contains
    USERS ||--o{ POSTS : authors
    POSTS ||--|{ POST_REVISIONS : records
    POST_REVISIONS ||--o| POST_REVIEWS : receives
    USERS ||--o{ POST_REVIEWS : reviews
    POSTS o|--o{ POSTS : replies
    POST_REVISIONS ||--o{ POST_REPORTS : receives
    POST_REPORTS ||--o| REPORT_DECISIONS : resolves
    USERS ||--o{ REPORT_DECISIONS : moderates
    USERS ||--o{ POST_REPORTS : submits
    POSTS ||--o{ POST_REACTIONS : receives
    USERS ||--o{ POST_REACTIONS : reacts
```

## Live episode updates

Leave an unlocked discussion open in two browser profiles. Approve a submitted post in the moderator profile. The other profile should fetch the new page automatically. Try a reply while the other viewer has **Replies** open. Edits to visible messages, hides and reaction changes also trigger refreshes. New pending text and reports stay out of viewer events. Use **Refresh** to check for new moderation work.

Inside an open episode discussion, **New reply to your post** shows the most recent unread alert by reply ID. **View replies** opens the parent thread, sorted newest first. **Mark as read** dismisses one version and advances to the next alert. The inbox refreshes on opening, reconnect, a change signal or manual refresh. Closed threads have no live badge.

Both notification routes require sequential viewing access. PostgreSQL derives alerts from approved replies and approved parents, excluding self-replies. A root post has one immutable author, so the read receipt needs only the reply and revision. A newly approved revision gets a fresh alert. Editing or hiding either post removes it from the visible inbox until both qualify again. This design covers existing approved replies, including those before migration 12. Redis never stores read receipts or notification bodies.

1. The browser sends a bearer-authenticated `POST /api/discussions/{episodeId}/live` without a body. The server checks sequential viewing access and returns a non-cacheable JSON object containing a single-use ticket valid for 15 seconds. Missing authentication returns 401, locked access 403 and unknown episodes 404.
2. Open a same-origin WebSocket at `/ws/discussions`. Vite forwards the upgrade to Spring Boot. Send only the ticket UUID as the first text frame within five seconds. Each connection subscribes to one episode. The URL carries no credential.
3. On `ready` and `changed:<event UUID>`, React fetches the active page through the authorized REST route. Only a committed change can schedule a refresh. Bursts can share one refresh. The server checks session status and viewing history before delivery and at idle heartbeats (`ping`, about every 25 seconds).
4. An invalid ticket or revoked access closes the socket with 1008. Access-token expiry closes it with 4001. React retries with a fresh ticket and increasing delays, stops on denied ticket requests and reloads the current page after reconnect. Closing the discussion cancels retries.

Set `GUARDIAN_REDIS_EVENTS=true` on each server to enable optional [Redis Pub/Sub](https://redis.io/docs/latest/develop/pubsub/) independently of the show cache. Use a dedicated Redis instance per environment. After commit, local sockets queue a refresh first. The relay publishes only the episode number and a random event UUID to `guardian:v1:discussions`. Each server ignores its last 4,096 event IDs, including its own echoes. Recipients still pass the local access check. Discussion text only comes from authorized API reads.

Pub/Sub can lose events during outages. Local updates continue, but a remote tab can stay stale until a refresh, another event or a socket reconnect. Redis recovery restores future delivery without replaying missed events. This channel is unsuitable for durable notifications.

The [Spring Boot WebSocket starter](https://docs.spring.io/spring-boot/reference/messaging/websockets.html) uses the project's managed dependency versions. Each server holds its own signing key, tickets and connections. Pin login, API calls and WebSocket upgrade to the same server in local tests. Before load-balanced deployment, configure shared signing keys and either sticky ticket routing or a shared atomic ticket store. A deployed proxy must forward WebSocket upgrades and preserve the browser origin over HTTPS/WSS. See [local socket and browser checks](tests/performance/README.md).

## TV catalog

[V3](backend/src/main/resources/db/migration/V3__create_tv_catalog.sql) defines the catalog. The optional demo imports [Breaking Bad](https://www.tvmaze.com/shows/169/breaking-bad) and [Black Clover](https://www.tvmaze.com/shows/31396/black-clover), including seasons and episodes. The discovery UI uses original SVG landscapes for these two series and a sunset illustration for other shows.

### Try discovery

Select **Discover shows** on the home page. Search for `clover`, open Black Clover, and choose a season. Use **Next** for more episodes. The show overview is collapsed by default and may include plot details. Its text is public. Episode titles are available separately through the protected API. **Back to shows** preserves the current filter within the tab. Show links use a URL fragment such as `#show/22` with the local database ID.

### Optional browser test

With both demo shows imported, the API on port 8080 and Vite running, run these commands from `frontend` in WSL. Playwright Core stays in a temporary directory. The browser download goes to the Playwright cache. If Chromium is already installed, skip the browser download and set `CHROMIUM_PATH` to its executable.

```bash
tools_dir="$(mktemp -d)"
npm install --prefix "$tools_dir" playwright-core@1.66.1 --no-fund --no-audit
"$tools_dir/node_modules/.bin/playwright-core" install chromium
NODE_PATH="$tools_dir/node_modules" node tests/catalog.browser.cjs
```

Set `CATALOG_URL` if Vite uses a different address. This test assumes five Breaking Bad seasons, at least two Black Clover seasons and a second page of episodes in season one. It checks mobile and desktop widths, search, navigation, overview visibility, refresh and retry after a simulated HTTP 503.

For signed-in checks, run the following command with the same browser setup. This creates two **persistent local test accounts** with random credentials and signs them out. Use a development database with the demo import refreshed after V5. The test assumes 62 eligible regular episodes for Breaking Bad.

```bash
NODE_PATH="$tools_dir/node_modules" node tests/viewing.browser.cjs
```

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

## Architecture

A Java 21 Spring Boot API serves a React and TypeScript client. PostgreSQL stores viewing history and discussions. Flyway manages schema changes. Spring WebSockets signal changes to clients connected to this instance. Optional Redis caches public show details and relays change signals between instances.

The key design challenge is watching out of order. Watching episode 5 alone leaves both 4 and 5 protected until the earlier regular episodes are watched. Feeds check viewing history on each request. Future notifications and live updates must use the same checks.

## Contributing

Read [AGENTS.md](AGENTS.md) before making changes. Keep secrets in local configuration. Record test conditions alongside any reported performance or classification results.

## Portfolio demo build

Run `npm --prefix frontend ci` and `npm --prefix frontend run build:demo` from the root. The separate React entry in `frontend/demo` shares the original theme and artwork. Serve the contents of `frontend/dist/demo` at `/SpoilerGuardian/`. The GitHub Pages source is the root of the `gh-pages` branch, containing only the generated files, an empty `.nojekyll` and the bundled font license from `frontend/node_modules/@fontsource/barlow-condensed/LICENSE` as `barlow-license.txt`. The regular frontend build and API remain separate. The demo is a simulation and must never contain real private content.

With Playwright configured as above, run `DEMO_URL=https://ayoogunss.github.io/SpoilerGuardian/ node frontend/tests/demo.browser.cjs` to verify both viewport sizes.
