# 090 — Support assistant: hybrid retrieval over policies + order-status tools

Date: 2026-12-05 (Asia/Taipei). Status: **design approved by the owner; R1 implemented (branch `claude/rag-r1-hybrid-retrieval-2075a2`, PR #37, not merged; default retrieval mode `vector` after the evaluation below), R2/R3 not started.** Baseline: `advanced-v2` @ `b2acf71`.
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

## R1 result (2026-12-05)

### What was built

- **Policies:** `backend/src/main/resources/support/policies/{returns,shipping,payment,warranty,invoice}.md`, rewritten from the FAQ
  in `DB/04_faq.sql` and marked `（範例）`. `PolicyCorpus` splits each file at `##`; the chunk id is `<file>-<section number>`
  (e.g. `returns-3`, ≤ 20 chars to fit `source_id`), the content is `<title>｜<heading>\n<body>`, and text before the first `##`
  (the sample notice) is not indexed. A malformed file fails startup. 16 chunks.
- **Schema (additive):** Flyway `V3__rag_policy_source.sql` and legacy `DB/17_rag_policy_source.sql` (idempotent) both append
  `'policy'` to `doc_embedding.source_type` and add `embed_model VARCHAR(100) NULL` (NULL = written before R1, so re-embedded).
  `FlywayAdoptionIntegrationTest` now also builds the full legacy chain 01–17 and checks that its `doc_embedding` and member-admin
  columns equal Flyway V1–V3's; the V1 adoption fingerprint is unchanged (01–15 were not touched).
- **Embedding-model guard:** every upsert stores `LlmClient.embedModel()`. At startup `EmbeddingIndexRunner` re-embeds a row when it is
  missing, its model differs or is unknown, its text changed, or its source row is newer; policy rows whose chunk no longer exists
  are deleted. `RetrievalService` (renamed from `VectorSearchService`) leaves rows of another model out of vector search (they still
  take part in BM25), skips any vector whose dimension differs from the query's, and `cosineSimilarity` now throws on a dimension
  mismatch instead of comparing the first `min(a, b)` components.
- **BM25:** `TextTokenizer` (NFKC; CJK runs → overlapping bigrams, one-character runs kept; Latin/digit runs → lower-cased words) and
  `Bm25Index` (k1 = 1.2, b = 0.75, IDF `ln(1 + (N − df + 0.5)/(df + 0.5))` so very common terms never get a negative weight),
  rebuilt with the vector cache on every reload. No new dependency.
- **Fusion:** `ReciprocalRankFusion`, Σ w/(k + rank), ties broken by best single rank. Knobs in `llm.rag.hybrid`:
  `candidates` (per retriever), `rrf-k`, `bm25-weight` (vector weight 1), defaults 5 / 60 / 0.5 from the evaluation; the design's
  20 / 60 / 1.0 is `HybridSettings.DESIGN_DEFAULT`. `llm.rag.mode` / `RAG_MODE` = `vector` (default after the evaluation) | `hybrid` |
  `bm25`; invalid values fail at startup. The API field `sources[].similarity` keeps its name and carries the active mode's score.
- **Models:** defaults `qwen3:8b` + `bge-m3` in `application.yml`, `.env.example`, `.env.prod.example`, `docker-compose.prod.yml`, the
  Ollama health check, README and the manual testing guide; chat requests send `"think": false`.
- **Tests:** unit tests for the tokenizer, BM25 (including the exact formula), RRF, the model/dimension guard and the three modes,
  the re-embedding rule, policy chunking (and that `eval.json` only names existing chunks); `SupportServiceTest` covers policy titles; `EmbeddingIndexServiceTest` covers storing the model and swallowing a DB error on upsert;
  `DocEmbeddingRepositoryIntegrationTest` runs against the legacy chain with `17_*.sql`. The test config now sets
  `llm.indexing.enabled=false` so the suite no longer calls whatever Ollama happens to run on the developer's machine at startup.

### Backend suite (`cd backend && mvn test`, Docker Desktop, local)

| run | test classes | tests | failures | errors | skipped |
|---|---|---|---|---|---|
| before R1 (`7b7a04b`) | 60 | 338 | 0 | 0 | 0 |
| after R1 round 1 | 69 | 380 | 0 | 0 | 1 (`RetrievalEvaluationTest`, needs `-Drag.eval=true`) |
| after R1 round 2 (tuning, default `vector`) | 69 | 384 | 0 | 0 | 1 (same) |

### Evaluation (real Ollama 0.40.21, `bge-m3`, RTX 3060 Ti)

Golden set `backend/src/test/resources/support/eval.json`: 30 questions, each listing every source that answers it and tagged with a
type: 20 **semantic** questions (`q..`, paraphrases of the FAQ/policy text) and 10 **keyword** questions (`k..`, short queries reusing
exact terms, numbers or product names from the corpus, e.g. `osii 按摩椅`, `退款 5-7 個工作天`, `離島配送`). Terms that do not occur in
the corpus at all (e.g. 鑑賞期, 發票載具) were left out: they cannot exercise keyword matching. Corpus: 3 products + 10 FAQ + 16 policy
chunks = 29 documents. Run (local only, skipped in CI; ~1 minute):

```
cd backend
mvn test -Drag.eval=true -Dtest=RetrievalEvaluationTest -Djacoco.skip=true   # report: target/rag-eval-report.md
```

**Round 1** (first 20 semantic questions, design settings: top 20 each, k 60, equal weights):

| mode | recall@4 | MRR@10 | questions with no relevant source in top 4 |
|---|---|---|---|
| hybrid | 0.808 | 0.803 | q02, q07 |
| vector | 0.983 | 1.000 | – |
| bm25 | 0.608 | 0.629 | q01, q02, q06, q07, q10 |

Hybrid lost because of the candidate depth, not a bug: with 29 documents and 20 candidates per retriever the vector list contains
nearly every document, so any document BM25 also returns gets two RRF terms and outranks the vector top hit that BM25 missed (q01:
`faq:7` is BM25 #4 and somewhere in the vector top 20, so it beats `faq:1`, vector #1). BM25 with character bigrams is also weak on
paraphrases (q06 寄出 vs 出貨, q07 日本 vs 海外).

**Round 2** (owner decision C, 2026-12-05): add keyword questions, then tune hybrid with a small grid fixed before the run: candidates per
retriever 20 / 10 / 5 × RRF k 60 / 10 × BM25 weight 1.0 / 0.5 (12 variants), with no per-question tuning. All variants were run in one
pass against the same index (recall@4 / MRR@10):

| variant | all recall | all MRR | keyword recall | keyword MRR | semantic recall | semantic MRR | misses (top 4) |
|---|---|---|---|---|---|---|---|
| **vector** | **0.989** | **1.000** | 1.000 | 1.000 | 0.983 | 1.000 | – |
| bm25 | 0.739 | 0.753 | 1.000 | 1.000 | 0.608 | 0.629 | q01, q02, q06, q07, q10 |
| hybrid c20 k60 w1.0 (design) | 0.872 | 0.869 | 1.000 | 1.000 | 0.808 | 0.803 | q02, q07 |
| hybrid c20 k60 w0.5 | 0.872 | 0.885 | 1.000 | 1.000 | 0.808 | 0.828 | q02, q07 |
| hybrid c20 k10 w1.0 | 0.872 | 0.869 | 1.000 | 1.000 | 0.808 | 0.803 | q02, q07 |
| hybrid c20 k10 w0.5 | 0.950 | 0.958 | 1.000 | 1.000 | 0.925 | 0.938 | – |
| hybrid c10 k60 w1.0 | 0.950 | 0.942 | 1.000 | 1.000 | 0.925 | 0.913 | – |
| hybrid c10 k60 w0.5 | 0.950 | 0.958 | 1.000 | 1.000 | 0.925 | 0.938 | – |
| hybrid c10 k10 w1.0 | 0.950 | 0.942 | 1.000 | 1.000 | 0.925 | 0.913 | – |
| hybrid c10 k10 w0.5 | 0.950 | 0.958 | 1.000 | 1.000 | 0.925 | 0.938 | – |
| hybrid c5 k60 w1.0 | 0.978 | 0.967 | 1.000 | 1.000 | 0.967 | 0.950 | – |
| **hybrid c5 k60 w0.5** (best hybrid) | **0.989** | **0.983** | 1.000 | 1.000 | 0.983 | 0.975 | – |
| hybrid c5 k10 w1.0 | 0.978 | 0.967 | 1.000 | 1.000 | 0.967 | 0.950 | – |
| hybrid c5 k10 w0.5 | 0.989 | 0.983 | 1.000 | 1.000 | 0.983 | 0.975 | – |

**Decision (owner's rule):** keep `hybrid` only if the best tuned hybrid is ≥ vector on overall recall@4 **and** MRR and not more than
~0.02 worse on the semantic subset; otherwise default to `vector`. The best hybrid (c5, w0.5; k 60 and 10 tie) equals vector on recall@4
(0.989) but is lower on MRR (0.983 vs 1.000, semantic MRR 0.975 vs 1.000, i.e. 0.025 worse), so **the default is now `vector`**.
`hybrid` and `bm25` stay selectable with `RAG_MODE`; the hybrid knobs default to the best variant (`llm.rag.hybrid.candidates` 5,
`rrf-k` 60, `bm25-weight` 0.5, env `RAG_HYBRID_*`).

**Why BM25 does not help here:** `bge-m3` already scores 1.000 on the keyword questions, so there is nothing for BM25 to recover, while
on paraphrases BM25 only adds noise. Shrinking the candidate depth and halving BM25's weight removes most of that noise but cannot beat
an already-perfect first rank. Caveats: the corpus (29 documents) and question set are small and written by the implementer, so the
differences come from a handful of questions. Hybrid should be re-evaluated when the corpus grows or gains content that embeddings
handle poorly (SKUs, model numbers, codes not seen in training), which is where keyword matching usually pays off.

## Out of scope

Streaming (SSE), multi-turn memory, the Claude provider, write actions through the assistant, rate limiting of the support endpoint.

## Resource note

`qwen3:8b` (≈5.2 GB) + `bge-m3` (≈1.2 GB) plus ~1.4 GB already used by the desktop is close to the 8 GB limit; if Ollama has to offload
layers to the CPU, answers get slower. R3 measures this instead of assuming it.
