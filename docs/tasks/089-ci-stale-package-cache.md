# 089 — Stale Docker layer cache let fixed Alpine CVEs fail the image gate

Date: 2026-12-05 (Asia/Taipei). Executor: Claude Code, single agent, risk Small. Merged as PR #35.

## Problem

The advanced-v2 run after merging PR #27 failed `docker-build` on the frontend image scan: 7 fixable HIGH findings in Alpine packages
(busybox / ssl_client CVE-2026-140044, libcrypto3 / libssl3 CVE-2026-107494 and CVE-2026-124709).

## Root cause

`frontend/Dockerfile` already runs `apk upgrade --no-cache` on top of `caddy:2-alpine`, but the CI log shows that step as `CACHED`: the
build uses `cache-from: type=gha`, and BuildKit's cache key for a `RUN` line does not change when the Alpine package index does. The layer
cached before the advisories were published was reused, so the fixed packages (busybox 1.37.0-r32, openssl 3.5.10-r0, both available
from a fresh `apk upgrade` on 2026-12-05) never reached the image.

## Solution

Both Dockerfiles declare `ARG PACKAGES_REFRESH` right before their package layer (`apk upgrade` / `apt-get install curl`), and the four CI
build steps (`docker-build` and `publish-image`, backend and frontend) pass `PACKAGES_REFRESH=${{ github.run_id }}`. A declared build arg is
part of the cache key of the `RUN` steps after it, so the package layer is rebuilt on every run while the dependency layers stay cached.
Local builds keep the default value `manual` (cached as before).

## Test result

- Local build with a new value: busybox 1.37.0-r32, libcrypto3/libssl3 3.5.10-r0.
- Trivy 0.74.0, same flags and `.trivyignore.yaml` as CI: 0 findings for the alpine packages and for `usr/bin/caddy`.
- actionlint clean; PR #35 CI green; the advanced-v2 push run after the merge was green including `docker-build` and `publish-image`
  (`deploy` skipped).

## Trade-offs

Every run now re-downloads the package index (seconds). A newly published OS advisory can turn the gate red on any push, which is the
gate working as intended rather than a regression.
