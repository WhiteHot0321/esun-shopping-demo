# 071 — Phase 3.3 #20: short-TTL cache for the public recommendation endpoint

Date: 2026-10-17 (Asia/Taipei). Executor: Claude Code. Branch: `advanced-v2`. Owner decision: follow the recommended option (cache), see 062.

## Decision and contract change

`GET /api/products/{id}/recommendations` is unauthenticated and costs ~0.4-0.55 s of DB CPU per call (062). `PublicRecommendationCache` (in-process, no new dependency) now fronts it.

- **Contract change vs #15:** a response may be up to `recommendation.cache-ttl-seconds` old (default 30; `0` disables). Each cached entry is still one REPEATABLE_READ snapshot; new orders, restocks and price changes show after expiry.
- Single-flight per `(productId, limit)`: a burst at expiry makes one DB call.
- Failures (404 unknown product, 400) are never cached; invalid `limit` bypasses the cache; the map is capped at 2000 entries (expired entries evicted first, otherwise requests fall through uncached).
- The personalised `/api/recommendations` is never cached.
- Cache is per backend instance (the production stack runs one).

## Not done (deliberate)

- **Rate limiting** was recommended as a complement but not implemented: the backend has no trusted-proxy / forwarded-header configuration, so behind Caddy every request has the same remote address and a per-IP limit would be either useless or a global throttle. Needs Caddy-level limiting (rate-limit plugin) or `server.forward-headers-strategy` with a trusted proxy; left as a follow-up.
- Roll-up table and time window were not chosen.

## Verification

- New `PublicRecommendationCacheTest` (6 cases: hit inside TTL, expiry and key independence, failures not cached, TTL 0 disables, 8-thread concurrent miss loads once, invalid limit bypass).
- `RecommendationIntegrationTest` clears the cache per call (it asserts live data); `OpenApiDocsTest` mocks the new bean.
- Targeted run `PublicRecommendationCacheTest, RecommendationServiceTest, RecommendationIntegrationTest, OpenApiDocsTest`: exit 0. Full `mvn clean test`: **314/314**, 0 failures/errors/skips, BUILD SUCCESS (JaCoCo gates run as part of the build).
- Not measured: actual latency/CPU under load with the cache; no independent review.

## Review and load check (2026-12-13)

Task 094 #4. Branch `claude/rec-cache-review-followup` off `advanced-v2` @ `ac11e00`. Executor Claude Code; reviewer Codex.
Correction to the 094 premise: `081` (2026-11-16) had already measured cache off/on and done a same-agent critical review; what
was still missing was a review by the other agent.

### 4A: Codex read-only review — FAIL, two P2

1. A full map evicts an expired entry that is being reloaded, so a second caller loads the same key concurrently.
2. The size check and the insert are not atomic, so concurrent new keys push the map past 2000.

P3 (not fixed): `application.yml` has no `recommendation.*` block; the 30 s default lives in `@Value`.

### 4B: fix

Entries carry a user count; insert and eviction run under a short lock on the map that never covers a database call; an entry is
not evicted while in use, and a never-loaded one is removed by its last user. Fresh hits stay lock-free. The same change closes
the low gap recorded in `081` (waiters kept an orphaned entry after a failed load, so a later caller loaded in parallel).

Red first, against the old code (3 of 13 failed, the same three in three runs): eviction during reload; a late caller after a
failed load; 32-thread new keys at cap - 1 (over the cap in round 0). After the fix 13/13 in three runs; full `mvn -B clean test`
430 tests / 0 failures / 1 skipped, JaCoCo met.

### Load check (the fixed jar; `bench/sqlperf/app_load.py`, unchanged)

One Windows 11 host (16 logical CPUs, Docker Desktop, client and server together), MySQL 8.0.46 with a 128 MB buffer pool,
`seed.sql` synthetic data, `limit=6`. Within a run both groups share one container and dataset and differ only in the TTL; the
TTL 0 group always runs first, so the second group sees a warmer buffer pool. `seed.sql` uses unseeded `RAND()`, so the two
runs have different data. The script needs `JWT_SECRET` in its environment now (a throwaway value was used). Raw results:
`bench/sqlperf/results/app-load-2026-12-13-run{1,2}.json`.

| scenario | measure | run 1: TTL 0 → 30 | run 2: TTL 0 → 30 |
|---|---|---|---|
| 19 repeats of one hot key | latency p50 (ms) | 391.5 → 1.8 | 371.4 → 1.7 |
| | latency p95 (ms) | 424.9 → 24.1 | 398.9 → 23.8 |
| | aggregates run for 20 calls | 20 → 1 | 20 → 1 |
| | container CPU per call (ms) | 379.6 → 20.8 | 370.6 → 20.8 |
| 32 callers on one cold key | latency p50 (ms) | 43.5 → 17.8 | 1086.3 → 323.2 |
| | latency p95 (ms) | 65.4 → 19.1 | 1682.0 → 324.7 |
| | aggregates run | 30 → 1 | 62 → 2 |
| | container CPU total (ms) | 234.6 → 49.5 | 16756.0 → 354.3 |
| 50 distinct keys (all misses) | latency p50 / p95 (ms) | 27.5 / 308.5 → 19.6 / 340.5 | 14.3 / 327.0 → 30.1 / 322.0 |
| | container CPU per call (ms) | 34.7 → 37.1 | 46.6 → 45.2 |

Reading: repeats of a key cost one load instead of one per request, and a burst on one key cost one or two instead
of 30 or 62; keys that miss gain nothing. The
ordering scenario (cache on only) returned 200 for all 400 orders per run at about 59-60 orders/s; it is not a comparison.

Limits: 19-50 samples per cell and two runs, so p95 is close to the maximum and shows direction only; the burst costs differ by
an order of magnitude between runs because the data differ; why run 1 counted 30 aggregates for 32 uncached calls was not
investigated. Rate limiting remains deferred.

### 4C: independent acceptance (Codex, read-only, 2026-12-13) — **PASS**

No P1/P2. Both 4A findings are fixed with red-to-green tests, and the table matches the two JSON files. Static review only.

P3: the two groups are not a pure TTL comparison, because TTL 30 runs second with a warmer buffer pool (disclosed above); the
first draft of the reading said a burst cost one load, but run 2 counted two (wording corrected).

