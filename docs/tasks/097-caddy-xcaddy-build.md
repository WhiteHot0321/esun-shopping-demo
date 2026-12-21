# 097 — Frontend image: Caddy rebuilt with xcaddy (patched x/net and klauspost/compress), Trivy exception removed

Date: 2026-12-20 (Asia/Taipei). Executor: Claude Code, single agent, risk Small (one Dockerfile stage plus an ignore-file cleanup).
Branch: `chore/frontend-xcaddy-build` (from `origin/advanced-v2` `ac11e00`). Supersedes the open parts of 087 and 093 (the Caddy exception) and
the "wait for a new Caddy release" decision recorded in `docs/project-state.md` on 2026-12-13. The owner chose option B of 093 ("自己用 xcaddy 編譯
Caddy"). Merge is the owner's.

## Task

Make the frontend image pass the Trivy gate without any Caddy exception, without waiting for a Caddy release that carries the dependency fixes.

## Problem

`caddy:2-alpine` is Caddy v2.11.9, linked against `golang.org/x/net` 0.60.0 and `github.com/klauspost/compress` 1.20.1. Trivy 0.74.0 reports
CVE-2026-78661 (x/net, HIGH, fixed in 0.62.0; accepted by an exception that expires 2026-12-28) and CVE-2026-116591 (klauspost/compress, HIGH,
fixed in 1.20.2; no exception, so `docker-build` has been red on `advanced-v2` since 2026-12-13 and `publish-image` was skipped). No Caddy release
carries either fix (newest release is still v2.11.9, 2026-11-05; the fixes are on `master` only).

## Root cause

The vulnerable code is not ours: it is two Go modules compiled into the upstream binary, and the upstream release lags its own `master`. The only
levers are an exception (accepts the risk), waiting (leaves CI red), or changing what is compiled into the binary.

## Solution

`frontend/Dockerfile` gets a `caddy-build` stage: `caddy:2.11.9-builder-alpine` runs
`xcaddy build v2.11.9 --replace golang.org/x/net=golang.org/x/net@v0.65.0 --replace github.com/klauspost/compress=github.com/klauspost/compress@v1.20.3`,
and the final stage copies that binary over `/usr/bin/caddy`. Same Caddy version, no extra modules, same Caddyfile. The final stage's base is now
pinned to `caddy:2.11.9-alpine` (it was the floating `caddy:2-alpine`) so the binary and the image around it cannot drift apart if `2-alpine` moves.
`.trivyignore.yaml` now has `vulnerabilities: []`: the CVE-2026-78661 entry is deleted, and with it the expiry on 2026-12-28.

First attempt pinned x/net v0.62.0 (the version named by 093). A rescan with today's Trivy database found two **new** HIGH findings in that
version, CVE-2026-97044 and CVE-2026-97047 (both fixed in 0.64.0), so the pin was moved to the newest release, v0.65.0 (2026-12-09).
`klauspost/compress` stays at v1.20.3 (fix is 1.20.2; v1.21.0 exists, not needed).

Second failure (CI run 50630971487 on `3196eaa`, `docker-build`): the Go stdlib inside the binary was v1.27.3 (the toolchain of the floating
`caddy:2.11.9-builder-alpine` tag on that runner), so six stdlib HIGH findings (CVE-2026-97044, -97047, -97048, -97049, -97050, -97053) were
reported against `usr/bin/caddy`. The fix is in Go 1.27.5. The builder stage now sets `ENV GOTOOLCHAIN=go1.27.5`, so the result no longer depends
on which builder image a runner pulls. Verified: `go version -m /usr/bin/caddy` reports go1.27.5; full image rebuilt and scanned with Trivy 0.74.0
and an empty ignore file, exit 0 (`usr/bin/caddy` 0 findings).

## Engineering concept

A dependency pin in a rebuilt binary is a decision with a shelf life too, just a different one from an exception: it stays correct only while
the pinned versions are not themselves flagged, and it stops being necessary the day upstream ships a release that includes them. The Dockerfile
comment and this file both record the exit condition. The 0.62.0 → 0.65.0 correction is the reason to scan the *built* image, not to trust the
version named in an advisory: advisories keep arriving against the version you just picked.

## Test result

All local, on Windows with Docker Desktop 29.8.0, Trivy `aquasec/trivy:0.74.0` (the version CI pins), flags as in CI
(`--scanners vuln --severity HIGH,CRITICAL --ignore-unfixed --exit-code 1`), scanning `docker save` tarballs.

| Check | Result |
|---|---|
| `caddy build-info` in the built image | x/net `v0.64.0 => v0.65.0`, klauspost/compress `v1.20.1 => v1.20.3`, Caddy `v2.11.9` |
| `caddy validate` on `frontend/Caddyfile` with the built binary | "Valid configuration" |
| Trivy on the built image, **empty** ignore file | exit **0**: Alpine 3.24.4 0 findings, `usr/bin/caddy` 0 findings |
| Trivy on the built image, the new `.trivyignore.yaml` | exit **0** (so `vulnerabilities: []` is accepted by Trivy) |
| Negative control: Trivy on official `caddy:2.11.9-alpine`, empty ignore file | exit **1**, 13 HIGH (Alpine busybox/openssl packages among them; the Dockerfile's `apk upgrade` is what clears those) |
| First attempt, x/net v0.62.0, empty ignore file | exit 1, 2 HIGH: CVE-2026-97044, CVE-2026-97047 (fixed in 0.64.0) |
| Container smoke test (`DOMAIN=localhost`, port 18443) | `/` 200 with the CSP, COOP, Permissions-Policy, Referrer-Policy, X-Content-Type-Options, X-Frame-Options and HSTS (`max-age=0`) headers; unknown route `/some/route` 200 `text/html` (SPA fallback); a real asset with `Accept-Encoding: gzip` returns `Content-Encoding: gzip` (250165 bytes identity); `/api/products` 502 because no backend runs there (expected, error is `lookup backend`) |
| `bash scripts/check-trivy-expiry.sh .trivyignore.yaml 14` | exit 0, "no exceptions" |
| `bash scripts/test/trivy-expiry.test.sh` | 29 passed, 0 failed |

**Not verified:** CI has not run (the `docker-build` and `publish-image` jobs are the real proof on a clean runner; Go modules are downloaded at
build time there). The backend image and the repo-wide `trivy fs` were not re-scanned (neither changed). Frontend Vitest and the Vite build were not
re-run (no frontend source change; the image build ran `npm ci` and `npm run build`). HTTP/3 (UDP 443), a real ACME certificate, and the proxy to a
live backend were not exercised; only the local self-signed path was. The build-time `xcaddy` fetch depends on the Go module proxy being reachable.
Trivy 0.77.0 exists; CI pins 0.74.0 and this was checked with 0.74.0 only.

## Trade-offs

- **Self-built binary.** Same version as upstream, but it is no longer the upstream image's binary, so Caddy's own rebuilds of the image no longer
  update it. The base is pinned to `2.11.9-alpine`, so a Caddy security fix needs a deliberate version bump (this stage and the pins removed or moved).
- **Build cost.** One more stage, a Go toolchain pull and module downloads; the GitHub Actions cache (`scope=frontend`) keeps repeat builds cheap.
- **Pins can age.** `v0.65.0` and `v1.20.3` were clean on 2026-12-20; a new advisory against either reopens the gate, exactly as 0.62.0 did.
- **Rejected: build from Caddy `master`** (176 unreleased commits, including a Caddyfile parser rewrite) and **renew the exception** (keeps a HIGH
  accepted, and did not cover CVE-2026-116591 anyway).

## Next step

When Caddy ships a release whose binary carries x/net >= 0.64.0 and klauspost/compress >= 1.20.2 (watch for v2.11.10): delete the `caddy-build`
stage and the pins, return to `FROM caddy:2-alpine`, and confirm the gate passes with the empty ignore file.
