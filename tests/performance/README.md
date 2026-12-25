# Episode discussion workload

Run from the repository root on Linux or WSL as a regular user. Build the JAR with the README's Maven verification command first. Use Java 21, Node 24, Bash, OpenSSL, Python 3, PostgreSQL 16 server and client tools (including pg_config and pg_stat_statements). The harness creates its own private temporary cluster on loopback port 55439. It creates four disposable users, starts the packaged application, then stops both processes and cleans up the cluster. Run one mode at a time.

```bash
bash tests/performance/local.sh uncached
bash tests/performance/local.sh cache
bash tests/performance/local.sh socket
bash tests/performance/local.sh relay
bash tests/performance/local.sh race
bash tests/performance/local.sh baseline
```

The HTTP checks use port 18085. The browser check uses port 8080 so the usual Vite proxy can reach it. Stop any other API on 8080 first. Run `npm --prefix frontend run dev` in another terminal. Use the Playwright setup in the root README, including CHROMIUM_PATH if necessary.

```bash
NODE_PATH="$tools_dir/node_modules" bash tests/performance/local.sh browser
```

## What each run checks

- **uncached** and **cache** issue ten identical public details requests and count the actual PostgreSQL show SELECTs. The cache mode requires Docker and creates its own disposable Redis 8.12.2 container on a random loopback port. It inspects the only key after private reads, checks the TTL, corrupts the cached JSON to exercise recovery, then stops that container and checks public fallback and private denial.
- **relay** uses Docker, a temporary Redis and two API processes on ports 18085 and 18086 sharing PostgreSQL. Each client signs in on its own server. It checks denial, matching refresh IDs, replay suppression, local delivery while Redis is stopped and remote delivery after restart. It then measures 33 approved replies to a second viewer on the other server. Discard three warmups. For the remaining 30, Node times the approval request through receipt of the remote WebSocket signal and the subsequent authorized inbox response using performance.now(). It checks for the signal every 2 ms and acknowledges each reply outside the timed interval. Requests are sequential with a deterministic delay before approval to vary timing relative to the 200 ms socket flush. The script reports nearest-rank percentiles on tenths of a millisecond. This excludes human review, rendering and external network latency.
- **socket** uses Node WebSocket clients to check anonymous and locked requests, invalid and replayed tickets, simultaneous subscribers, episode isolation and the exact event format. It exercises rechecks after progress removal and logout. A pending post and a duplicate review must not trigger a refresh.
- **race** releases HTTP clients together using a thread barrier. Eight duplicate submissions must return one ID. Eight likes must leave one reaction. Four edits using the same expected revision must yield one 200 and three 409s. A review racing a new edit may succeed before the edit or return 409 afterwards. Neither ordering may publish the latest unreviewed text.
- **browser** uses separate Chromium contexts for an author, a reader, a moderator and a viewer missing episode 5. It exercises submission, approval, sorting, reactions, replies, report dismissal, editing, keyboard dismissal and narrow layouts. It also checks that live delivery preserves an unsent draft, forces a disconnect during an edit and verifies the restored connection refreshes the page without exposing the edit.
- **baseline** loads 10,000 synthetic root posts in episode 6 of one 12-episode season. One author, one revision each, 6,000 approved, 2,000 pending and 2,000 blocked. No reactions or reports. It checks title reveal isolation and public catalog search, then warms the feed with 10 reads. It measures 100 sequential authenticated GETs to `/api/discussions/6/posts?size=20&before=5000` and checks the exact IDs, cursor and absence of protected markers. A viewer missing episode 5 then repeats the request ten times. Each must return an empty 403.

Timing uses Python perf_counter_ns around each local urllib request through body decoding. Each request opens a connection. Percentiles use nearest rank. pg_stat_statements counts application SELECT statements separately for allowed and denied requests. The harness replays the captured feed SQL with the same bound values under guardian_app using EXPLAIN (ANALYZE, BUFFERS). The replay is separate from the HTTP timing and can have a different plan from a pooled connection.

This single-reader check provides a starting point for Day 6. Realistic distributions of users, reports, replies, reactions and edits, sustained concurrency, cache comparisons and matched repeated trials remain separate work.

## Recorded on 2026-12-22

Ubuntu 24.04 WSL2 on an Intel Core i9-14900HX, 32 logical CPUs visible, 16,177,252 KiB RAM visible. Java 21.0.13.1, Spring Boot 4.2.1, PostgreSQL 16.16 installed in WSL, localhost, default JVM settings. Application and client shared the machine. No Redis. No deliberate cache flush after warmup.

| Run | p50 ms | p95 ms | p99 ms | Allowed reads | Empty 403s |
| --- | ---: | ---: | ---: | ---: | ---: |
| [Exploratory](exploratory.txt) | 5.206 | 6.689 | 7.306 | 100/100 | 10/10 |
| [Backend 7fdd0a7](day5.txt) | 4.504 | 6.542 | 7.956 | 100/100 | 10/10 |

The first run preceded the parent visibility fix in the report queue and the extra reveal and search checks. The measured feed query was identical. These are two observations of the same workload. The difference does not establish an improvement.

In both runs, allowed root pages used three SELECTs each (session, viewing history, feed). Denied pages used two and never ran the feed query. The final replay took 0.690 ms of SQL execution time. To fetch 21 rows including the pagination lookahead, the merge join examined 4,027 review entries (3,021 returned plus 1,006 filtered). Test whether bounding both sides of the join by cursor reduces work at deeper pages. Recheck the cost of counts when the reaction table is populated before making index changes.

## Day 6 notification delivery on 2026-12-25

Run `bash tests/performance/local.sh relay` after Maven verify. Application source at 35f7a6c, with the measurement script in this commit. WSL2 Linux 6.6.87.2, Intel Core i9-14900HX, 32 logical CPUs and 15 GiB visible memory. Java 21.0.13.1, Node 24.24.0, PostgreSQL 16.16, Redis 8.12.2. Both servers ran locally with normal JVM settings, Redis event delivery enabled and public cache disabled. The disposable database had four accounts, one season with 12 episodes, two root posts and 33 replies after the run.

All 30 measured approvals returned the expected recipient-only reference through the second server. Median by nearest rank was 123.6 ms, p95 was 216.8 ms, and maximum was 219.4 ms. This is a single sequential trial, separate from the cached API latency target. No concurrent capacity estimate follows from this sample.

Milliseconds in run order after three warmups

```text
164.5 87.1 216.6 154.6 62 210.9 119.2 53.7 182.3 108.3
35.8 162.7 91.2 219.4 147.4 74.6 195.5 123.6 53.2 182.8
108.3 32.7 171.4 82 216.8 144.8 70.9 197.1 128.4 47.5
```

## Local k6 workloads

Use [Grafana k6 v2.4.0](https://github.com/grafana/k6/releases/tag/v2.4.0) on PATH. Build the application with Maven verify first. Run one command at a time from the repository root. The cached run also needs Docker. All three create the same 10,000-post dataset as baseline. The performance input file with temporary session tokens lives inside the private cluster directory and is deleted during cleanup. Keep only the JSON summary lines.

```bash
k6 version
bash tests/performance/local.sh feed
bash tests/performance/local.sh public
bash tests/performance/local.sh cached
```

- **feed** adds 500 distinct synthetic accounts and acquires 500 real access tokens before timing. Every tenth viewer lacks episode 5. Steps use 50 and 200 VUs for 10 seconds each, then 500 for three 20-second trials. Each VU requests the same deep page as baseline. The script checks all 20 IDs, bodies and the next cursor, or an empty 403 for locked viewers. The public cache and Redis event relay are off.
- **public** and **cached** each call GET /api/shows/1 with 100 VUs for a 10-second warmup followed by three 15-second trials. Only cached enables the Redis public cache. Each trial counts show SELECTs via pg_stat_statements. The server and cache stay warm within a variant. A new application and database start for the other variant. Expect one hot key, no cold catalog distribution.
- Each step starts a fresh k6 process using [constant virtual users](https://grafana.com/docs/k6/latest/using-k6/scenarios/executors/constant-vus/) with a 250 ms pause after each response. A VU runs one request at a time. The started count measures participating clients, including time spent waiting between requests. Zero WebSockets run during these HTTP tests.
- Divide valid 200 reads by wall seconds measured around the whole k6 subprocess, including startup and final drain. Count expected 403s separately. The custom trend uses k6 HTTP duration for valid 200s only, excluding connection setup, think time and local body validation. Unexpected statuses, wrong responses or protected content fail the run. Repeated trials use the same accounts. Each fresh process includes connection ramp-up and the final iteration can finish after the nominal duration. Compare medians of trial p95s, reporting all three values. These short local tests do not establish production capacity.

The `cache` mode also runs a Node 24 marker audit before corrupting the public key. It submits 33 replies with immediate programmatic review, discards three warmups, checks delivery IDs and inspects the private and public response paths. See [results and limitations](../../docs/BENCHMARKS.md).
