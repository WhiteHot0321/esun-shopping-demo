# esun-shopping — Advanced Version

Spring Boot + Vue shopping cart, originally an interview take-home (2026/4), now being
extended for **deep technical learning**, not just feature completion. Priorities: fix
known defects → use the project as a training ground for backend/full-stack practices →
actually understand each decision → keep token usage efficient. In that order — learning and
correctness come before token efficiency, not after.

## Current state and Codex coordination

Read docs/project-state.md before selecting work. The phase summary and agent table below are short on purpose and can lag behind code. Read AGENTS.md for risk-based collaboration: small reversible changes use one agent; critical changes require independent Codex/Claude review, and implementation roles may be exchanged. The subagent defaults below apply after this routing decision, not to every small task. Pilot task specifications live in docs/tasks/. Follow the task's explicit scope and keep one writer per checkout.

## Git strategy

- `main` — original interview submission, untouched.
- `advanced-v2` — all new development happens here.
- `.gitignore` is in place; `node_modules` / `backend/target` were previously tracked by
  mistake and have been removed from version control.

## Phase status

Details, evidence and open items are in docs/project-state.md; this is only the outline.

- **Phase 1 (11 known defects): done**, sealed 2026-09-16.
- **Phase 2 candidates: done**, except the two below. Done: service unit tests, rollback and
  Testcontainers tests, member table + JWT, `payStatus` enforcement, `App.vue` split + Vue
  Router + Pinia, GitHub Actions CI/CD, OpenAPI, Redis stock cache.
- **Not started** (learning experiments, only when explicitly asked): an optimistic vs.
  pessimistic locking comparison, and a DDD layering experiment. The code uses pessimistic
  row locks and conditional updates; no version-column variant has been built or measured.
- **Phases 3 and 4**: see docs/project-state.md. What is left needs a real host, an external
  account or an owner decision.

Phase 1/2 write-up and rationale: Notion — "Spring Boot MVC購物車專案(玉山2026/8)".

## Subagents

Defined in `.claude/agents/*.md` (not duplicated here — this file stays short since it
loads into every session).

| Agent | Model | Auto-delegate? | Use for |
|---|---|---|---|
| `project-explorer` | Haiku | Yes | Read-only lookups: locating files, tracing dependencies/impact scope |
| `implementation-engineer` | Sonnet | Yes (default) | Fixes and features: Java/Vue/SQL/Docker/CI work, tests, normal review |
| `test-engineer` | Sonnet | Yes | Unit, concurrency/rollback and Testcontainers tests |
| `learning-mentor` | Sonnet | **No — explicit only** | Socratic walkthrough of a concept, not a direct fix |

Reserve Opus (manual `/model opus` for a single exchange, not a standing agent) for
genuinely deep trade-off analysis: concurrency/deadlock analysis, Redis architecture,
optimistic vs. pessimistic locking, DDD layering, auth architecture. Don't use it for
routine coding.

`architecture-reviewer` is deliberately not created — only formalize it if "which approach and
why" conversations start recurring, not before.

### Invoking learning-mentor

This agent never auto-triggers, even on requests that sound like they want teaching —
phrasing alone can't reliably distinguish "explain this to me" from "just fix it and tell
me why" (see `implementation-engineer`'s existing habit of a brief 2-3 sentence concept
note on every fix). Invoke it explicitly:

- `@agent-learning-mentor ...`, or
- prefix the message with `教學模式:` or `mentor:`

## Skills

Actually installed on this machine: `code-review-skill`, `generate-test-cases`,
`generate-tests`. Used ad hoc (e.g. during review, or when a fix needs a test written) —
not preloaded into any agent by default. `Codegraph`, `Graphify`, and a dedicated
brainstorming skill are **not installed** — don't reference them as if they exist; revisit
this section if they're added later.

## Context / token efficiency

- Prefer targeted reads over full-repo scans — most items only touch 1-3 files.
- Keep subagent summaries concise: what changed, files touched, build result, test
  result, concept demonstrated, next step.
- `/clear` when moving to an unrelated item.
- `/compact` when the current task's context is still relevant but has grown large.
- Don't re-scan the repo just to write a Notion update — reuse the current task's summary.

## Documentation template

⚠️ **Before writing to Notion, read the "AI 寫入規範" page to avoid formatting corruption.**

After each item, produce this block (pasteable into Notion):

```markdown
## Task
## Problem
## Root Cause
## Solution
## Engineering Concept   ← what this demonstrates, for interview-story purposes
## Test Result
## Trade-offs (if any)
## Next Step
```

Pure status/TODO updates can be Haiku-level; the technical-note fields above need Sonnet.
Don't invoke Opus for documentation unless the entry is documenting an actual
architecture decision.
