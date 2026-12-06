# 093 — Trivy exception CVE-2026-78661 (Caddy), renewed to 2026-12-28

Date: 2026-12-06 (Asia/Taipei). Executor: Claude Code, single agent, risk Small. Branch: `chore/trivy-caddy-fix` (from `origin/advanced-v2` `1aea826`).
Follows task 087 (the previous renewal, to 2026-12-14). The owner chose the renewal after seeing the facts below ("續期到 12-28"). Merge is the owner's.

## Task

Check whether upstream Caddy now ships a fix for `CVE-2026-78661` before the exception on `usr/bin/caddy` lapses on 2026-12-14; delete the
entry if so, otherwise report the options and let the owner decide.

## Problem

The frontend image gate (`docker-build`, `supply-chain-gate`) fails on any fixable HIGH/CRITICAL. After 2026-12-14 Trivy stops applying the
entry, so both jobs would go red on whatever push comes next.

## Root cause

Unchanged from 087: the frontend image is `caddy:2-alpine`, whose statically linked Caddy carries `golang.org/x/net` v0.60.0; the
`html` parser has a quadratic-cost DoS (HIGH, GHSA-75pg-wvh3-34jr), fixed in x/net 0.62.0.

## Solution

Checked public sources only (GitHub API, Docker Hub API); no image was rebuilt.

| Item | Value (2026-12-06) |
|---|---|
| Newest Caddy release | v2.11.9, published 2026-11-05 — no newer one |
| `go.mod` x/net at tag `v2.11.9` and on branch `2.11` | **v0.60.0** |
| Fix on `master` | commit `31f9f0cb` ("build(deps): update vulnerable deps", #8368), 2026-11-06: x/net v0.60.0 -> **v0.62.0** (one day after v2.11.9) |
| `master` vs `v2.11.9` | 176 commits ahead, not a backport |
| Docker Hub `caddy:2-alpine` / `2.11.9-alpine` | same digest `sha256:003a97808e78…`, updated 2026-11-13; no tag with the fix |
| Release outlook | milestone `v2.11.10` exists (open, 0 open / 18 closed issues, no due date); no date found |
| NVD | not checked |

Sources: <https://github.com/caddyserver/caddy/releases> (releases), <https://github.com/caddyserver/caddy/commit/31f9f0cb99491fdd1a27f82793b78d216c5b2a76> (fix on master),
<https://github.com/caddyserver/caddy/milestone/97> (v2.11.10 milestone), `go.mod` at ref `v2.11.9` / `2.11` / `master` via the GitHub contents API,
<https://github.com/advisories/GHSA-75pg-wvh3-34jr> (advisory), <https://hub.docker.com/_/caddy/tags> (tags and digests, via the Docker Hub API).

Upstream has the fix but nothing shippable carries it, so the exception is **renewed, not deleted**: same scope (`usr/bin/caddy`), same
not-reachable reasoning, `expired_at` 2026-12-14 -> **2026-12-28**, tracking pointer -> this file, header comment and statement record the
2026-12-06 re-check. Only `.trivyignore.yaml` changed (plus this file, the task index and `docs/project-state.md`).

## Engineering concept

An exception is a decision with a shelf life, and renewing is only honest if the check is repeated. This time the check found a real change
(the fix landed on `master`) and the right response is still to wait: the alternatives (a self-built Caddy via `xcaddy`, or a build from
`master`) trade a two-week, availability-only finding for a build stage and a self-maintained binary, or for 176 unreleased commits including
a Caddyfile parser rewrite.

## Test result

| Check | Before | After |
|---|---|---|
| `bash scripts/check-trivy-expiry.sh .trivyignore.yaml 14` | exit 0, **warning**: expires 2026-12-14 (8 days), 1 needs attention | exit 0, `ok`: expires 2026-12-28 (22 days), 0 need attention |
| `bash scripts/test/trivy-expiry.test.sh` | 29 passed, 0 failed | 29 passed, 0 failed |
| `.trivyignore.yaml` parsed as YAML | — | 1 entry, `CVE-2026-78661`, `expired_at` 2026-12-28 |

**Not verified:** NVD was not checked. Trivy was not run locally (the Docker daemon was not running) and the frontend image was not rebuilt, so "still reported"
rests on upstream facts, not on a fresh scan; the two checks that matter (frontend image with the new file passes, and fails without the
entry) are left to CI. `frontend/Caddyfile` has not changed since 2026-09-29, so the handler list behind the not-reachable argument is the
one assessed in 087; which Caddy module calls the HTML parser is still unidentified.

## Trade-offs

Options put to the owner, who chose **A** on 2026-12-06 (Asia/Taipei):

- **A (chosen): renew to 2026-12-28.** Keeps a HIGH finding accepted for 14 more days, availability only, in a handler set that does not
  parse HTML. Reachability is inferred from the handler list (`caddy adapt`), **not proven**: the Caddy module that calls the parser was
  never identified. The expiry warning (from 2026-12-14) keeps the date visible.
- **B: `xcaddy` build pinned to x/net 0.62.0.** Removes the exception but adds a build stage and a self-maintained binary, and the
  Caddyfile behaviour would need re-validating.
- **C: build from `master`.** 176 unreleased commits, including breaking changes and a Caddyfile lexer/parser rewrite.
- **D: another tag.** None carries the fix; `2.11.9-alpine` is the same digest as `2-alpine`.

## Next step

- By **2026-12-28** (warning starts 2026-12-14): check for Caddy v2.11.10 and a `caddy:2-alpine` digest newer than `sha256:003a97808e78…`.
  If x/net >= 0.62.0 is in, delete the entry; otherwise re-decide (and consider the `xcaddy` option if the wait keeps growing).
