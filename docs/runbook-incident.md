# Incident runbook

Applies to the single-host production stack (`docker-compose.prod.yml` + `docker-compose.monitoring.yml`).
Every alert in `monitoring/prometheus/alerts.yml` links to a section here. Owner: the maintainer (single owner;
there is no on-call rotation). Compose shorthand used below:

```bash
C="docker compose -f docker-compose.prod.yml -f docker-compose.monitoring.yml --env-file .env.prod"
```

Open the UIs over an SSH port-forward or locally: Prometheus `127.0.0.1:9090`, Alertmanager `127.0.0.1:9093`,
Grafana `127.0.0.1:3000` (dashboard "ESUN Shop overview"). Follow one request through the logs with its
`X-Correlation-Id` response header: `$C logs backend | grep <id>` (logs are one JSON object per line).

## Retention and export policy

| Data | Where | Kept | Note |
|---|---|---|---|
| Metrics | Prometheus volume | 15 days or 2 GB, whichever is reached first | Older samples are deleted automatically. |
| Alert state | Alertmanager volume | Until silences/notifications expire | Not a history store. |
| Application logs | Docker json-file logs of the `backend` container | Until the container is recreated | No shipping/export is configured. Copy logs out before `down`/recreate if they are needed: `$C logs --no-color backend > backend-$(date +%F).log`. |
| Dashboards | Git (`monitoring/grafana/dashboards`) | Versioned | Read-only in Grafana; change them in Git. |

Not covered: off-host log/metric export and long-term retention. Add them only with a real destination.

## Triage first (2 minutes)

1. `$C ps` — which containers are unhealthy or restarting?
2. Grafana "ESUN Shop overview": backend up, 5xx ratio, p95, order failures, DB pool.
3. `$C logs --since 15m backend | grep -E '"level":"(WARN|ERROR)"'` — recent warnings/errors with correlation ids.
4. Decide: user-visible impact now (page-level) or a slow-burn warning.

## BackendDown

Meaning: Prometheus cannot scrape the backend management port (or has no target at all).
1. `$C ps backend` and `$C logs --tail 100 backend`.
2. Crash loop with a configuration message: fix `.env.prod` (a missing/weak secret is refused at startup by design).
3. Database unreachable: `$C ps mysql`; see the DB steps under DbPoolSaturated.
4. Otherwise restart: `$C restart backend`; confirm `$C ps` shows `healthy` (healthcheck = readiness).
Recovery check: alert clears within ~1 minute after the target is up again.

## HighHttp5xxRatio

Meaning: more than 5% of non-actuator requests return 5xx with real traffic.
1. Find the failing endpoint in Grafana (or query `sum by (uri) (rate(http_server_requests_seconds_count{status=~"5.."}[5m]))`).
2. Grep the backend logs for `ERROR` around the start time and follow one `correlationId`.
3. If it began with a deploy, roll back to the previous image tag (`BACKEND_IMAGE` in `.env.prod`) and `$C up -d backend`.
Recovery check: 5xx ratio below 1% for 10 minutes.

## HighP95Latency

Meaning: p95 above 1 s for 10 minutes.
1. Check DB pool panel (active near max, or pending > 0) and lock retries: contention usually shows there first.
2. Check JVM heap; if near max, see JvmHeapHigh.
3. Check host CPU/memory (`docker stats --no-stream`); Ollama inference shares the host with the app.
Recovery check: p95 below 1 s.

## OrderFailureRatioHigh

Meaning: more than 20% of order attempts fail in 10 minutes (at least 5 failures). Failures include business
rejections such as sold out, so first separate those from errors.
1. Grep logs for order failures and their causes: `$C logs --since 15m backend | grep -i order`.
2. Sold-out spikes are expected during a promotion; errors (5xx, lock exhaustion) are not — go to the matching section.
Recovery check: failure ratio back under 20%.

## PaymentFailuresElevated

Meaning: five or more provider-verified declines in 15 minutes.
1. Confirm whether the provider is degraded (provider status page / test a payment on the stage environment).
2. Verify callback signatures are still accepted: unverified callbacks are rejected before this counter, so a signature
   or secret mismatch shows up as 4xx on the callback URL, not here.
3. Orders with declined payments stay retryable by the buyer; no data repair is needed.

## OrderLockRetriesElevated

Meaning: more than 20 internal deadlock/lock-wait retries in 10 minutes. Retries absorb this today; it is an early
warning that hot products are contending.
1. Identify the hot product from order logs; consider scheduling a restock or limiting a promotion.
2. Watch OrderLockRetriesExhausted — if it starts, contention is beyond what retries absorb.

## OrderLockRetriesExhausted

Meaning: at least one order failed after three attempts and the buyer received a conflict answer.
1. Check the DB: `$C exec mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot -e "SHOW ENGINE INNODB STATUS\G"' | sed -n '/LATEST DETECTED DEADLOCK/,/WE ROLL BACK/p'`.
2. Reduce concurrency on the affected product; buyers can safely retry (order submission is idempotent per request id).
3. If it persists, treat as HighHttp5xxRatio and consider rolling back the last release.

## StockCacheDegraded

Meaning: the Redis stock path latched to DB-only after a Redis failure. Orders still succeed against MySQL (correct,
slower); the latch never clears by itself.
1. Restore Redis: `$C ps redis`, `$C logs --tail 50 redis`, `$C restart redis` if needed.
2. Reconcile the counters with the database. Do this with the backend stopped so no order is in flight, because the counters are
   only re-seeded from MySQL when they are missing (`setIfAbsent` at startup), so a drifted counter would otherwise survive the restart:
   ```bash
   $C stop backend
   $C exec redis sh -c 'redis-cli -a "$REDIS_PASSWORD" --no-auth-warning --scan --pattern "stock:*" | xargs -r redis-cli -a "$REDIS_PASSWORD" --no-auth-warning DEL'
   $C start backend      # startup re-seeds every counter from the database
   ```
   The backend logs `Stock audit: no drift` on its next audit cycle (default every 60 s) when the counters match.
   Products created or restocked through the API keep their counters in sync since task 065; direct SQL changes to `product.quantity` do not, and are the usual cause of drift.
Recovery check: `shop_stock_cache_degraded` is 0 after the restart and stays 0.

## OllamaUnavailable

Meaning: for 5 minutes the backend could not reach Ollama, or Ollama answered without one of the configured chat/embed
models (`shop_llm_ollama_up` = 0; probed through `/api/tags`, cached 30 s). Only the customer support assistant is
affected; orders, payments and readiness are not (Ollama is outside the readiness group by design). The series exists only
when `LLM_PROVIDER=ollama`. To take the assistant offline on purpose instead, set `LLM_PROVIDER=none` in `.env.prod`, run `$C up -d`,
then `$C --profile ollama rm -sf ollama` (Compose leaves a container running when its profile is switched off).
1. `$C ps ollama` and `$C logs --tail 50 ollama` — crashed, restarting or out of memory?
2. `$C exec backend curl -s localhost:8081/actuator/health/dependencies` shows the mode:
   `UNAVAILABLE`/`TIMEOUT` (network or process) versus `REACHABLE_MISSING_MODELS` (models deleted or not pulled).
3. Missing models: `$C exec ollama ollama pull <model>` for the model named in `OLLAMA_CHAT_MODEL`/`OLLAMA_EMBED_MODEL`.
4. Otherwise `$C restart ollama`; the gauge recovers without a backend restart.
   If the backend first started while the model was missing, its search index is empty and the assistant answers 503; the backend
   retries every 60 s and logs `Embedding 索引完成` once the index is built (task 103), so no backend restart is needed.
Recovery check: `shop_llm_ollama_up` is 1 within about 30 s of Ollama answering again; the alert resolves on the next
evaluation.

## JvmHeapHigh

Meaning: heap above 90% of max for 10 minutes.
1. Look at the heap trend; a saw-tooth that keeps its floor high suggests a leak, a flat high line suggests undersizing.
2. Restart as a stop-gap (`$C restart backend`); raise `JAVA_OPTS` (`-XX:MaxRAMPercentage`) only if the host has headroom.
3. Capture evidence before restarting if a leak is suspected (heap dump is not configured here).

## DbPoolSaturated

Meaning: connection pool nearly exhausted or requests are waiting for a connection.
1. `$C exec mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot -e "SHOW FULL PROCESSLIST"'` — long-running or blocked statements?
2. Long lock waits usually accompany lock-retry metrics; see OrderLockRetriesElevated.
3. Restarting the backend releases the pool; fix the slow statement before raising the pool size.

## Alert delivery (optional)

Default: no receiver. Alerts are visible in Alertmanager (`127.0.0.1:9093`) and Prometheus (`/alerts`) only.
To deliver them to a webhook (Alertmanager's JSON webhook format; chat services that need their own payload format need
an adapter in between):
1. On the host, write the URL into a file outside the repository, e.g. `install -m 0444 /dev/null <dir>/alert-webhook-url`
   then edit it, inside a directory only the deploy user can enter (`chmod 0700 <dir>`). The container user (`nobody`)
   must be able to read the file itself; the directory permission keeps other host users out.
2. Set `ALERT_WEBHOOK_URL_FILE=<dir>/alert-webhook-url` in `.env.prod`.
3. `$C -f docker-compose.alerting.yml up -d alertmanager`. Without step 2 this command refuses to render.
4. Prove delivery once: `$C -f docker-compose.alerting.yml exec alertmanager amtool alert add DeliveryCheck severity=warning
   --alertmanager.url=http://localhost:9093` and confirm it arrives after about 30 s (group_wait).
Rotating the URL: replace the file content and `restart alertmanager`. Alertmanager redacts the URL in its own logs.
Validate config changes with `bash scripts/test/monitoring-config.test.sh` (Docker only).

## After any incident

Record what happened, the trigger, what fixed it and the follow-up in `docs/tasks/` (or the Notion Log). If an alert
was noisy or late, change its threshold in `monitoring/prometheus/alerts.yml`, extend `alerts.test.yml`, and re-run:

```bash
docker run --rm -v "$PWD/monitoring/prometheus:/w" -w /w --entrypoint promtool prom/prometheus:v2.55.1 test rules alerts.test.yml
```
