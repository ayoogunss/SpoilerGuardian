# SpoilerGuardian performance and interview notes

Measured locally on 2026-12-25. Application revision [fdf142c](https://github.com/ayoogunss/SpoilerGuardian/commit/fdf142c), [k6 harness and feed results](https://github.com/ayoogunss/SpoilerGuardian/commit/31a2367). See the [workloads and commands](../tests/performance/README.md#local-k6-workloads).

The load generator and services shared an Intel Core i9-14900HX machine running WSL2 Linux 6.6.87.2, 32 logical CPUs and 15 GiB available to WSL. Temurin 21.0.13.1, Spring Boot 4.2.1, PostgreSQL 16.16, Redis 8.12.2, Docker 29.10.2, Node 24.24.0 and k6 2.4.0. All requests used loopback HTTP. There was no external network, TLS or browser rendering in the timings.

## Authenticated feed

Each trial used 500 k6 clients with unique JWT sessions, 450 eligible and 50 missing episode 5. Each read the same page before post 5,000 in episode 6. The data included 6,000 approved, 2,000 blocked and 2,000 pending root posts with one revision each. Every client paused 250 ms after each response. Login and seeding were outside the timed interval. Redis was disabled. No sockets were open. Warmup steps at 50 and 200 VUs are in the [raw summaries](../tests/performance/feed.jsonl).

| Trial | Valid reads | Expected 403s | Reads/s | p50 ms | p95 ms | p99 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 35,386 | 3,950 | 1,739.65 | 2.98 | 9.95 | 34.33 |
| 2 | 35,479 | 3,950 | 1,743.50 | 2.87 | 8.60 | 32.20 |
| 3 | 35,365 | 3,950 | 1,737.33 | 2.99 | 11.20 | 35.54 |

All 118,080 requests passed validation. Each successful response matched the 20 expected IDs, texts and cursor. Every expected denial returned an empty 403. Median trial p95 was 9.95 ms. The median throughput was 1,739.65 valid reads/s. These are separate medians across three 20-second runs. Rate uses full subprocess wall time. An exploratory k6 counter rate exceeded the pacing limit, so all reported runs used independent Python timing.

**How far does this scale?** 500 VUs was the highest load tested. A client can be sleeping, so this does not imply 500 simultaneous in-flight requests. The test measures a warm, read-only page with one author. A production estimate needs longer runs on separate hosts, varied pages, writes and less predictable access patterns.

**What would you tune next?** In a separate [single-reader replay](../tests/performance/day6-baseline.txt), a merge join read 3,021 passing review rows and filtered another 1,006 to collect 21 candidates. The extra candidate determines pagination. Compare the plan with cursor bounds on the review side before changing indexes. This replay used four accounts. There is no evidence yet that the 500-user run used the same plan.

## Public show details

One hot show, 100 VUs, three 15-second trials per variant after a 10-second warmup. An isolated server ran without caching first, followed by a fresh server with Redis. The [raw summaries](../tests/performance/catalog.jsonl) include warmups. Each measured trial returned 6,000 valid responses with zero errors.

| Variant | Trial p95 values in ms | Median p95 | Median reads/s | Show SELECTs across timed trials |
| --- | --- | ---: | ---: | ---: |
| PostgreSQL | 4.62, 3.53, 5.04 | 4.62 ms | 394.48 | 18,000 |
| Warm Redis | 5.63, 6.02, 4.44 | 5.63 ms | 393.90 | 0 |

**Did caching help?** Redis removed repeated show queries once warm. It added a network hop and JSON handling for a small DTO. Median trial p95 increased by about 1 ms, and the ranges overlapped. Both variants met the 200 ms target in this test. Keep the cache optional. Fixed pacing limits throughput, and trial order could influence the results.

**What about cold starts?** Warmup recorded 100 show queries for one cold key and p99 of 940 ms. This is consistent with concurrent cache misses. The timed window fit inside the 60-second TTL. Test request coalescing and repeated expirations before claiming similar savings across a larger catalog.

## Delivery and spoiler checks

Run `bash tests/performance/local.sh cache` with Node 24 and Docker. See the [samples and named checks](../tests/performance/disclosure.txt). Two authenticated sockets ran on one server. The intended viewer subscribed to episode 6 and a control connection subscribed to episode 4. The script submitted 33 sequential replies, immediately requesting moderator approval after each submission. It waited for a change signal before the next submission. After three warmups the nearest-rank p50/p95/max for 30 samples were 124.3/218.5/218.8 ms from submission start through receipt of the signal. This includes a scripted review round trip and excludes refetch and rendering. All 33 signals arrived with distinct IDs, no duplicates or missing signals through the observation window, and no changes on the control socket. No disconnect was induced during timing.

The audit executed 12 named scenarios once each with zero unexpected disclosures. It checked pending and locked feeds, locked ticket issuance, episode isolation, safe frame format, recipient-only notification references, foreign and locked inboxes, edited replies in the feed and inbox, catalog search and the single public Redis key. Positive checks verified eligible readers saw the approved markers. These are defined regression cases. They cannot detect every misclassified spoiler. The 11,850 locked feed attempts in the load trials are repetitions of one rule.

**How do disconnected users catch up?** The socket carries an opaque change ID. An authorized GET recovers current data, including unread reply alerts, when a discussion opens or reconnects. A separate Day 6 browser test forced one disconnect and recovered a missed edit. The [two-server trial](../tests/performance/README.md#day-6-notification-delivery-on-2026-12-25) stopped Redis once, confirmed local delivery and resumed remote updates after restart. Its 216.8 ms p95 measures approval through the peer inbox response. It has different timing boundaries from the single-server trial. Neither test establishes exactly-once delivery.

## Resume bullets

- Built a Java 21 and Spring Boot discussion API backed by PostgreSQL, sustaining a median 1,740 successful reads/s with 9.95 ms median trial p95 across three local k6 runs with 500 virtual users and 10,000 posts.
- Implemented authenticated WebSockets and Redis Pub/Sub across two Spring Boot instances, measuring 216.8 ms p95 from approval to a second viewer’s inbox response across 30 sequential local trials.
- Enforced episode-level access across REST, notifications and WebSockets, verifying 11,850 empty HTTP 403 responses under load and zero unexpected disclosures in 12 targeted regression scenarios.
