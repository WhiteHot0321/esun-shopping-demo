# 091 — Review request: support assistant order tools + optional auth on `/api/support/ask` (task 090 R2)

```text
CLAUDE → CODEX HANDOFF
STATUS: READY_FOR_REVIEW
TASK_ID: 090-R2
RISK: CRITICAL (authorization: which member's orders the assistant may read)
IMPLEMENTER: Claude Code (Opus 5.5), branch claude/rag-r2-order-tools
REVIEWER: Codex (independent review required by AGENTS.md; the implementer has not self-approved)
BASELINE: advanced-v2 @ f678fe6 (R1 merged, PR #37)
MERGE: not merged; owner merges after the review passes
```

Date: 2026-12-05 (Asia/Taipei).

## Requirement (derive expected behaviour from this, before reading the implementation)

From `docs/tasks/090-rag-support-hybrid-and-order-tools.md` → "Owner decisions" and "Order tools (R2) — authorization-critical":

1. `POST /api/support/ask` stays public. Order tools are offered to the model **only** when the request carries a valid JWT.
2. Tools: `get_order_status(order_id)` and `list_my_recent_orders(limit ≤ 5)`. Read-only.
3. The member is bound server-side from the JWT. No tool takes a member id or email; extra model arguments are ignored.
4. Ownership through the existing `OrderStatusService.getMine/listMine` (no new SQL). Foreign and unknown order ids give the
   **same** "not found" result.
5. At most 2 tool rounds; tool results go back to the model as data; the system prompt requires every number to come from
   context or tool output.
6. `JwtAuthFilter`: on `/api/support/ask` only, a present token is validated with the protected-route rules (signature,
   expiry, member status, token version). Missing → anonymous (told to log in for order questions). Invalid → 401.

## Review scope (Codex review-only gate)

- **Core files (read these, ≤ 5):**
  1. `backend/src/main/java/com/esun/shop/security/JwtAuthFilter.java`
  2. `backend/src/main/java/com/esun/shop/service/SupportOrderTools.java`
  3. `backend/src/main/java/com/esun/shop/service/SupportService.java`
  4. `backend/src/main/java/com/esun/shop/controller/SupportController.java`
  5. `backend/src/test/java/com/esun/shop/integration/SupportOrderToolsIntegrationTest.java`
- Secondary (only if needed): `llm/OllamaLlmClient.java`, `llm/{ChatMessage,ChatResult,ToolCall,ToolSpec}.java`,
  `SupportOrderToolsTest`, `SupportServiceTest`, `JwtAuthFilterTest`, `OllamaLlmClientTest`; unchanged dependency
  `service/OrderStatusService.java` (`getMine`, `listMine`).
- **One optional verification command** (needs Docker for Testcontainers, ~2 min):
  `cd backend && mvn -q test -Djacoco.skip=true -Dtest=SupportOrderToolsIntegrationTest,SupportOrderToolsTest,SupportServiceTest,JwtAuthFilterTest,OllamaLlmClientTest`
- **Excluded:** R1 retrieval code, R3 frontend/README, Ollama availability, the Spring Boot 4 migration (task 088, other branch).
- Diff: `git diff f678fe6..claude/rag-r2-order-tools -- backend/`.

## Threat model — what to check

| # | Threat | Where it is handled | Evidence |
|---|---|---|---|
| T1 | **IDOR via order id**: a member asks about someone else's order | `SupportOrderTools.getOrderStatus` → `OrderStatusService.getMine(orderId, memberId)` filters on owner; NOT_FOUND mapped to one constant map | IT `foreignOrderLooksExactlyLikeAnUnknownOrder` (byte-identical tool result); unit `foreignAndUnknownOrdersGiveTheSameNotFoundResult` |
| T2 | **Prompt-injected tool arguments** (`member_id`, `email`, role…) | `execute(call, memberId)` reads only `order_id` / `limit`; `memberId` comes from `SupportController` ← request attribute set by `JwtAuthFilter` | IT `memberIdOrEmailSuppliedByTheModelIsIgnored` (Bob logged in, model asks for Alice → not found / only Bob's order); mutation check below |
| T3 | **Tools offered without a verified identity** | `SupportService.answer`: blank member → plain `chat()` (no tools parameter at all); `SupportOrderTools.execute` throws on blank member | IT `anonymousCallerIsOfferedNoToolsAndToldToLogIn`; unit `refusesToRunWithoutAnAuthenticatedMember` |
| T4 | **Token edge cases**: garbage, tampered signature, other secret, expired, stale `token_version`, disabled member, `Bearer ` with empty token, non-Bearer scheme, empty header | `JwtAuthFilter.isOptionalAuthRoute` + shared `authenticate()` (same code path as protected routes) | IT `garbageTamperedOrForeignSignedTokenIs401`, `expiredTokenIs401`, `tokenFromBeforeAVersionBumpIs401`, `tokenOfADisabledMemberIs401` — each also asserts the model was never called; slice `askSupport_withInvalidToken_returns401InsteadOfAnsweringAnonymously` |
| T5 | **Silent downgrade**: invalid token treated as anonymous | filter returns 401 before the controller | same tests as T4 (status 401, not 200) |
| T6 | **Unbounded model/tool loop** (cost, DB load) | `SupportService.answerWithOrderTools`: ≤ 2 rounds, ≤ 3 executed calls per round, then one final call with **no** tools; tool calls in that reply are ignored | IT `toolRoundsAreCappedAtTwoAndTheFinalCallOffersNoTools`; unit `memberAnswer_capsToolRounds…`, `…AtMostThreeToolCallsPerRound`; `max-tool-rounds` > 2 fails startup |
| T7 | **Write actions** through the assistant | Only the two read tools exist; unknown tool names return an error without touching orders | unit `unknownToolIsReportedWithoutTouchingOrders` |
| T8 | **Over-sharing to the model** | Tool results exclude receiver name / phone / address and member id | IT `ownOrderIsAnsweredFromTheToolResult` (no receiver strings); unit `getOrderStatus_alwaysUsesTheBoundMember…` |
| T9 | `limit` abuse (`100`, `"abc"`, negative, huge) | `clampLimit` → 1..5 | IT `recentOrdersAreCappedAtFive…` (6 orders, limit 100 → 5); unit `clampLimit` |

**Mutation checks run by the implementer** (each reverted afterwards; not part of the commits):

- Tools trust a model-supplied `member_id` → `SupportOrderToolsIntegrationTest.memberIdOrEmailSuppliedByTheModelIsIgnored` and
  both `SupportOrderToolsTest` member-binding tests fail.
- Filter skips validation on the support route → all four 401 integration tests and the slice test fail (status 200).
- Loop allows 3 rounds → `SupportServiceTest.memberAnswer_capsToolRoundsAndAsksOnceMoreWithoutTools` fails.

## Implementation choices not spelled out in the spec (please confirm or reject)

1. **Any `Authorization` header** on `POST /api/support/ask` must be a valid Bearer token: a non-Bearer scheme, `Bearer `
   with nothing after it and an empty header value are 401 too (the spec says "a present Bearer token is validated"; this
   is the stricter reading so a malformed header is never silently anonymous).
2. **Per-round cap of 3 executed tool calls** (not in the spec): further calls in the same round get an error result
   without running.
3. After the round cap the model is asked once more **without tools**; a blank reply becomes a fixed fallback text. Model
   calls per question ≤ 3.
4. **Data minimisation**: tool results omit receiver name/phone/address and the member id.
5. A SELLER or ADMIN using the assistant gets only the orders **they placed as a buyer** (`getMine`/`listMine`), never the
   seller/admin scope.
6. The answer's `sources` list is unchanged (no order entries); how the frontend shows order results is left to R3.
7. Config `llm.support.max-tool-rounds` (default 2, allowed 0..2; larger values fail startup).

## Known residual risks (not fixed in R2)

- **Indirect prompt injection through tool data**: product names are seller-controlled and appear in `get_order_status`
  results. The worst case is a misleading answer to the same member; there is no write tool and no cross-member access.
- "Every number must come from context or tool output" is enforced **only by the prompt**; nothing server-side checks the
  model's answer.
- Foreign vs unknown order ids return identical results, but `getMine` reads the row before filtering on the owner, so a
  timing side channel is theoretically possible — the same as the existing `GET /api/orders/{id}`.
- No rate limit on `/api/support/ask` (out of scope in 090); one authenticated question costs at most 6 owner-scoped
  order lookups.
- OpenAPI still lists `/api/support/ask` as public without documenting the optional bearer token.

## Manual check against local Ollama (informational, not a merge gate)

See task 090 → "R2 result". Summary: with the service's own system prompt and tool specs sent in `OllamaLlmClient`'s wire
format, `qwen3:8b` called `get_order_status` / `list_my_recent_orders` with the right arguments, answered from the tool
results, did **not** call a tool for the injection prompt ("use member_id=alice@…"), and told the anonymous caller to log
in. This was a direct `/api/chat` run with simulated tool results, not the running backend.

## Follow-up after the review (Spring Boot 4)

Codex review at `d7f96ed`: **PASS**, choices 1–7 accepted. The branch then merged `advanced-v2` with PR #28 (Spring Boot 4.1.3,
Jackson 3) and migrated its code mechanically (`bb604df`). One behaviour difference, **090-JSON-01**: string-form tool
arguments with trailing tokens now parse as empty arguments instead of the first JSON object; the owner accepted the stricter
behaviour (as in 088-JSON-03) and `OllamaLlmClientTest.stringArgumentsWithTrailingTokensBecomeEmptyWhileWellFormedFormsStillParse`
pins it. Authorization and member binding are unaffected. Details in task 090 → "Spring Boot 4 follow-up".

## Expected review output

`PASS`, `FAIL`, `BLOCKED` or `NEEDS_ARCH_DECISION`; on anything but PASS, one `CODEX → CLAUDE CORRECTION TASK` (AGENTS.md
format). Please also say whether choices 1–7 above are acceptable.
