# 090 — Support assistant: hybrid retrieval over policies + order-status tools

Date: 2026-12-05 (Asia/Taipei). Status: **design approved by the owner, not started.** Baseline: `advanced-v2` @ `b2acf71`.
This is the optional item from the wrap-up plan ("訂單客服 RAG"); it is new functionality, not part of the wrap-up criteria.

## Goal

Extend the existing product Q&A (`POST /api/support/ask`) into a customer-service assistant that

1. answers **policy** questions (returns, shipping, payment, warranty, invoices) from versioned policy documents using **hybrid retrieval**
   (BM25 + vector, fused), and
2. answers **order-status** questions by letting the model **call read-only tools** that query the database for the caller's own orders,
3. running fully locally on **Ollama** (RTX 3060 Ti, 8 GB VRAM).

## Owner decisions (2026-12-05)

| Topic | Decision |
|---|---|
| Chat model | `qwen3:8b` (8.2B, Q4_K_M, 5.2 GB, supports tools), thinking disabled for latency. Becomes the default `OLLAMA_CHAT_MODEL`. |
| Embedding model | `bge-m3` (multilingual, ~1.2 GB). Becomes the default `OLLAMA_EMBED_MODEL`. Pulled locally on 2026-12-05. |
| Policy source | Markdown files in the repo: `backend/src/main/resources/support/policies/*.md`, chunked by heading, indexed at startup. Sample content is written from the existing FAQ and marked as sample. |
| Who can query orders | The endpoint stays public. Order tools are offered **only when the request carries a valid JWT**; the member is taken from the token, never from the model. Anonymous callers get product/policy answers and are told to log in for order questions. |

## Current state (verified 2026-12-05)

- `SupportService` → `VectorSearchService.search` (in-memory cosine over every `doc_embedding` row) → `LlmClient.chat(system, user)`.
  Corpus: `product` and `faq` only. No keyword retrieval, no tools.
- `LlmClient` has `chat` and `embed` only; `OllamaLlmClient` calls `/api/chat` (non-streaming) and `/api/embeddings`.
- `doc_embedding.source_type` is `ENUM('product','faq')` in both the legacy chain (`backend/DB/04_faq.sql`) and Flyway `V1`.
- `/api/support/ask` is a public route in `JwtAuthFilter.isPublicRoute`; the filter returns before reading any token on public routes.
- `OrderStatusService.getMine(orderId, memberId)` / `listMine(...)` already enforce ownership; the tools must reuse them, not new SQL.
- **Latent defect to fix in R1:** `cosineSimilarity` uses `min(a.length, b.length)`. Rows embedded by an older model (nomic-embed-text,
  768 dims) mixed with a new model (bge-m3, 1024 dims) would be compared silently and wrongly. The index must record the embedding model
  and re-embed rows from a different model.

## Design

### Retrieval (R1)

- **Corpus:** product rows, FAQ rows, and policy chunks (one chunk per `##` section, with the document title prefixed). New source type
  `policy` (schema: Flyway `V3` + legacy `backend/DB/17_*.sql`, additive only).
- **BM25:** in-process, rebuilt with the vector cache. Tokenizer: CJK text as overlapping character bigrams (plus single characters for
  one-character runs), Latin/digit runs as lower-cased words. No new dependency; k1 = 1.2, b = 0.75.
- **Vector:** unchanged cosine search, plus the embedding-model guard above.
- **Fusion:** Reciprocal Rank Fusion, score = Σ 1 / (60 + rank), over the top 20 of each retriever; final top-K (default 4).
- `llm.rag.mode = hybrid | vector | bm25` (default `hybrid`) so the three can be compared.
- **Evaluation:** a golden set of about 20 questions with expected source ids (`src/test/resources/support/eval.json`) and a local-only
  runner that reports recall@4 and MRR for each mode against real Ollama. Not run in CI (no Ollama there).

### Order tools (R2) — authorization-critical

- Tools offered to the model only when the caller is authenticated:
  - `get_order_status(order_id)` → status, payment status, items, totals, timeline (from `OrderView`).
  - `list_my_recent_orders(limit ≤ 5)` → id, created time, status, total.
- The member id is bound server-side from the JWT. No tool takes a member id or email; any extra argument from the model is ignored.
- Ownership through `OrderStatusService.getMine/listMine`. A foreign or unknown order id returns the same "not found" result
  (no enumeration).
- At most 2 tool rounds per question; tool results are passed back as data, and the system prompt requires every number in the answer to
  come from context or tool output.
- `JwtAuthFilter`: on `/api/support/ask` only, a present Bearer token is validated with the same rules as protected routes (signature,
  expiry, member status, token version). Missing token → anonymous. Invalid token → 401, consistent with the rest of the API so the
  frontend clears it.
- Read-only: no tool can cancel, pay or change anything.

### Frontend and docs (R3)

`SupportChat.vue` sends the token when logged in and renders order results; README gains the model setup (`ollama pull qwen3:8b`,
`ollama pull bge-m3`) and the evaluation numbers. The demo compose stays without Ollama.

## Phases, risk and acceptance

| Phase | Risk / review | Acceptance |
|---|---|---|
| **R1** hybrid retrieval + policies + model guard + eval | Medium; single agent, self review | Unit tests for tokenizer, BM25, RRF and the model guard; existing support tests pass; eval report with recall@4/MRR for the three modes on real Ollama; full backend suite green |
| **R2** order tools + optional auth on the support route | **Critical (authorization)**; independent review by the other agent per AGENTS.md | Integration tests (Testcontainers, stub LLM issuing tool calls): own order answered; foreign order → not found; anonymous → no tools offered; invalid/expired/old-version token → 401; model-supplied member id ignored; tool-round cap enforced; full backend suite green |
| **R3** frontend + README + live check | Small | Vitest for the chat component; a recorded live run with `qwen3:8b` + `bge-m3` (answers, latency, VRAM) |

Each phase gets its own branch and PR into `advanced-v2`.

## Out of scope

Streaming (SSE), multi-turn memory, the Claude provider, write actions through the assistant, rate limiting of the support endpoint.

## Resource note

`qwen3:8b` (≈5.2 GB) + `bge-m3` (≈1.2 GB) plus ~1.4 GB already used by the desktop is close to the 8 GB limit; if Ollama has to offload
layers to the CPU, answers get slower. R3 measures this instead of assuming it.
