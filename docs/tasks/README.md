# docs/tasks — 任務紀錄索引

這個資料夾是**歷史紀錄**：每份檔案是某個任務當時的規格、提示詞、審查與驗證證據，多半寫完就不再更新，所以內容可能與現在的程式碼不同（例如舊的預設密碼、已移除的流程）。

- **想知道現在的狀況**：看 [../project-state.md](../project-state.md)（已驗證的現況）與根目錄 [README.md](../../README.md)。
- **想知道某個決策的來龍去脈**：在下表找到對應任務。編號大致依時間遞增。
- 這些檔案可以整個略過而不影響專案運作。

| 檔案 | 標題 |
|---|---|
| [001-claude-audit.md](001-claude-audit.md) | 任務 001：訂單併發與回滾覆蓋率靜態稽核 |
| [001-order-concurrency-audit.md](001-order-concurrency-audit.md) | Task 001: Order concurrency and rollback coverage audit |
| [001-order-concurrency-result.md](001-order-concurrency-result.md) | Task 001 — Read-only Claude pilot verified |
| [002-deterministic-rollback-test.md](002-deterministic-rollback-test.md) | Task 002: Deterministic partial-write rollback regression |
| [003-claude-review-request.md](003-claude-review-request.md) | Task 003 independent review |
| [003-claude-review.md](003-claude-review.md) | （無標題） |
| [003-phase25a-idempotency.md](003-phase25a-idempotency.md) | Task 003 — Phase 2.5 A: order idempotency |
| [003-phase25a-result.md](003-phase25a-result.md) | Task 003 — Phase 2.5 A result (in progress) |
| [004-phase2-jwt-appvue-result.md](004-phase2-jwt-appvue-result.md) | Task 004 — Phase 2 JWT / App.vue 收尾 |
| [005-phase25-result.md](005-phase25-result.md) | Task 005 — Phase 2.5 completion result |
| [006-phase25-acceptance-review.md](006-phase25-acceptance-review.md) | Phase 2.5 C/B independent acceptance review |
| [006-phase25-repair-review.md](006-phase25-repair-review.md) | （無標題） |
| [007-phase15-baseline-acceptance.md](007-phase15-baseline-acceptance.md) | Task 007 — Phase 1.5 最新基準線與 Phase 2.5 分組驗收 |
| [007-phase2-acceptance.md](007-phase2-acceptance.md) | Task 007 — Phase 2 acceptance |
| [007-phase2-review-request.md](007-phase2-review-request.md) | （無標題） |
| [007-phase2-review-result.md](007-phase2-review-result.md) | Task 007 — Phase 2 independent review result |
| [008-phase15-result.md](008-phase15-result.md) | Task 008 — Phase 1.5 B0 基準執行結果（2026-09-16） |
| [009-login-db-connection-fix.md](009-login-db-connection-fix.md) | Task 009 — Phase 2 登入失敗修復（JDBC allowPublicKeyRetrieval） |
| [010-phase25-followup-3round-outage.md](010-phase25-followup-3round-outage.md) | Task 010 — Phase 2.5 後續任務：三輪重複驗收 + Redis outage 演練 |
| [011-phase25-3round-result.md](011-phase25-3round-result.md) | Task 011 — Phase 2.5 子任務 A 結果：B0/C3/R3 三輪重複驗收（2026-09-16） |
| [012-phase25-redis-outage-result.md](012-phase25-redis-outage-result.md) | Task 012 — Phase 2.5 Task 010B: Redis outage/recovery drill result |
| [013-phase25-final-acceptance.md](013-phase25-final-acceptance.md) | Phase 2.5 final acceptance — 2026-09-16 |
| [013-phase25-live-outage-review.md](013-phase25-live-outage-review.md) | Phase 2.5 live outage test independent review |
| [013-phase25-outage-drill-result-zh.md](013-phase25-outage-drill-result-zh.md) | Task 013（中文版）— Phase 2.5 子任務 B 結果：Redis outage／恢復演練（2026-09-16） |
| [014-phase21-acceptance.md](014-phase21-acceptance.md) | Phase 2.1 acceptance — LLM product support chat (2026-09-16) |
| [015-order-history-candidate.md](015-order-history-candidate.md) | Task 015 (candidate, not yet scheduled) — order history view |
| [016-feature-gap-analysis.md](016-feature-gap-analysis.md) | esun-shopping 功能缺陷分析 & Phase 3+ 路線圖 |
| [017-buyer-feature-list.md](017-buyer-feature-list.md) | esun-shopping 買家（Buyer）功能需求清單 & 缺口分析 |
| [018-maintainer-feature-list.md](018-maintainer-feature-list.md) | esun-shopping 維護者（Maintainer / Ops）功能需求清單 & 缺口分析 |
| [019-phase3-role-based-split-plan.md](019-phase3-role-based-split-plan.md) | Phase 3 三角色清單整合：切割與實作策略 |
| [020-rbac-endpoint-audit.md](020-rbac-endpoint-audit.md) | Task 020 — RBAC API 端點稽核 |
| [024-phase30-backup-restore-result.md](024-phase30-backup-restore-result.md) | Task 024 — Phase 3.0 #4 備份與恢復演練 |
| [025-phase31-password-reset-atomicity.md](025-phase31-password-reset-atomicity.md) | Task 025 — Phase 3.1 #5 password-reset atomicity correction |
| [026-shipping-address-book.md](026-shipping-address-book.md) | Task 026 — Phase 3.1 #7 收件地址簿 |
| [027-cart-persistence.md](027-cart-persistence.md) | Task 027 — Phase 3.1 #8 購物車持久化 |
| [028-product-reviews-system.md](028-product-reviews-system.md) | Task 028 — Phase 3.1 #9 商品評論系統 [Buyer + Seller] |
| [029-phase31-review-prerequisite-audit.md](029-phase31-review-prerequisite-audit.md) | Independent Audit — Phase 3.1 #9 prerequisites |
| [030-phase31-review-product-review-audit.md](030-phase31-review-product-review-audit.md) | Independent Audit — Phase 3.1 #9 product review system |
| [031-seller-product-management.md](031-seller-product-management.md) | Phase 3.1 #10 — 賣家商品管理後台 [Seller] |
| [032-phase31-profile-closure.md](032-phase31-profile-closure.md) | Task 032 — Phase 3.1 #6 個人資料編輯收尾 |
| [033-order-status-flow.md](033-order-status-flow.md) | Task 033 — Phase 3.1 #11 訂單狀態流程 [Seller + Buyer] |
| [034-audit-log.md](034-audit-log.md) | Task 034 — Phase 3.1 #12 操作稽核日誌 [Maintainer] |
| [035-payment-integration.md](035-payment-integration.md) | Task 035 — Phase 3.2 #13 金流整合 [Critical] |
| [036-coupon-system.md](036-coupon-system.md) | Task 036 — Phase 3.2 #14 優惠券系統 [Tier 3] |
| [037-recommendation-system.md](037-recommendation-system.md) | Task 037 — Phase 3.2 #15 推薦系統 [Tier 3] |
| [037-snapshot-review-request.md](037-snapshot-review-request.md) | Read-only independent review: RECOMMENDATION-SNAPSHOT |
| [038-k6-load-suite.md](038-k6-load-suite.md) | Task 038 — Phase 3 k6 load / stress suite [Critical-adjacent] |
| [039-cicd-automation.md](039-cicd-automation.md) | Task 039 — Phase 3.2 #16 CI/CD 自動化 [Maintainer / Small-Medium] |
| [040-api-docs.md](040-api-docs.md) | Task 040 — Phase 3.2 #17 API 文件 (Swagger / OpenAPI) [Small] |
| [041-testcontainers-docker29-compatibility.md](041-testcontainers-docker29-compatibility.md) | Task 041 — Docker 29 Testcontainers compatibility |
| [042-image-upload-concurrency-review.md](042-image-upload-concurrency-review.md) | Independent read-only review request — Task 042 |
| [042-image-upload-concurrency.md](042-image-upload-concurrency.md) | 042 圖片上傳併發修復 |
| [043-production-deployment-plan.md](043-production-deployment-plan.md) | 043 正式部署計畫（Phase 3.3 #18） |
| [044-b1-production-hardening-review.md](044-b1-production-hardening-review.md) | 044 審查合約 — Phase 3.3 #18 B1 正式部署程式碼硬化 |
| [048-mon01-health-management-security.md](048-mon01-health-management-security.md) | Task 048 — MON-01 health probe separation and management security |
| [049-mon02-redis-ollama-dependencies.md](049-mon02-redis-ollama-dependencies.md) | MON-02 — Redis degradation and Ollama dependency status |
| [050-mon03-order-http-metrics.md](050-mon03-order-http-metrics.md) | MON-03 訂單計數與 HTTP 延遲指標 |
| [051-mon04-payment-failure-metrics.md](051-mon04-payment-failure-metrics.md) | MON-04 — payment failure metrics and callback deduplication |
| [052-mon05-integration-acceptance.md](052-mon05-integration-acceptance.md) | MON-05 integration acceptance and correction |
| [053-phase33-18-b2-flyway.md](053-phase33-18-b2-flyway.md) | 053 — Phase 3.3 #18 B2 Flyway design and spike |
| [054-phase33-19-observability-scoping.md](054-phase33-19-observability-scoping.md) | 054 — Phase 3.3 #19 observability and production alerting scoping |
| [055-phase33-20-sql-performance-scoping.md](055-phase33-20-sql-performance-scoping.md) | 055 — Phase 3.3 #20 SQL performance and capacity baseline scoping |
| [056-phase33-21-production-security-scoping.md](056-phase33-21-production-security-scoping.md) | 056 — Phase 3.3 #21 production security hardening scoping |
| [057-phase33-18-b2-external-resources-checklist.md](057-phase33-18-b2-external-resources-checklist.md) | 057 — Phase 3.3 #18 B2 外部資源檢查清單 |
| [058-phase33-18-b2-compose-caddy.md](058-phase33-18-b2-compose-caddy.md) | 058 — Phase 3.3 #18 B2 容器拓撲實作（Compose／Caddy） |
| [059-phase33-18-b3-vm-preparation-prompt.md](059-phase33-18-b3-vm-preparation-prompt.md) | 059 — Phase 3.3 #18 B3 VM 準備提示詞 |
| [060-phase33-18-b3-tunnel-mode.md](060-phase33-18-b3-tunnel-mode.md) | 060 — Phase 3.3 #18 B3: tunnel mode instead of a rented VM |
| [061-phase33-19-observability-implementation.md](061-phase33-19-observability-implementation.md) | 061 — Phase 3.3 #19 observability implementation (OBS-01 to OBS-03) |
| [062-phase33-20-sql-performance.md](062-phase33-20-sql-performance.md) | 062 — Phase 3.3 #20 SQL performance and capacity baseline (SQLPERF-01 to 03) |
| [063-phase33-21-sec01-supply-chain-gate.md](063-phase33-21-sec01-supply-chain-gate.md) | 063 — Phase 3.3 #21 SEC-01: repository supply-chain gate |
| [064-phase33-21-sec02-edge-and-container-hardening.md](064-phase33-21-sec02-edge-and-container-hardening.md) | 064 — Phase 3.3 #21 SEC-02: edge headers, container hardening and network segmentation |
| [065-phase33-21-sec03-secrets-and-least-privilege.md](065-phase33-21-sec03-secrets-and-least-privilege.md) | 065 — Phase 3.3 #21 SEC-03: secrets inventory, runtime least privilege, and a Redis stock-sync defect found on the way |
| [066-phase33-21-sec04-backup-lifecycle.md](066-phase33-21-sec04-backup-lifecycle.md) | 066 — Phase 3.3 #21 SEC-04: encrypted backups, retention and restore drill |
| [067-phase33-22-closeout-and-status.md](067-phase33-22-closeout-and-status.md) | 067 — Phase 3.3 closeout: what is proven, what is not, and what happens next |
| [068-maintainer-console-plan.md](068-maintainer-console-plan.md) | 068 維護者視角（Maintainer Console）功能規劃 |
| [069-maintainer-console-prompts.md](069-maintainer-console-prompts.md) | 069 維護者視角提示詞（Phase 4.#1–#4） |
| [070-phase33-18-b3-local-deploy.md](070-phase33-18-b3-local-deploy.md) | 070 — Phase 3.3 #18 B3: local deploy script for tunnel mode |
| [071-phase33-20-recommendation-cache.md](071-phase33-20-recommendation-cache.md) | 071 — Phase 3.3 #20: short-TTL cache for the public recommendation endpoint |
| [072-phase33-22-ecpay-stage-runbook.md](072-phase33-22-ecpay-stage-runbook.md) | 072 — #22: one real ECPay stage payment with an inbound callback (owner steps) |
| [073-phase4-demo-slice-prompts.md](073-phase4-demo-slice-prompts.md) | 073 維護者介面 demo 切片提示詞（M0 會員管理 + M4 營運儀表板） |
| [074-phase4-3-member-admin.md](074-phase4-3-member-admin.md) | 074 Phase 4.#3 — M0 會員管理 + token 撤銷 |
| [075-phase33-18-b3-deploy-pipeline-prompts.md](075-phase33-18-b3-deploy-pipeline-prompts.md) | 075 — Phase 3.3.#18 B3 部署管線提示詞（A 定位 / B 實作 / B' VM 實測 / C 驗收） |
| [076-tailscale-funnel-public-url.md](076-tailscale-funnel-public-url.md) | 076 — Tailscale Funnel as the stable public URL for tunnel mode |
| [080-phase33-19-observability-closeout.md](080-phase33-19-observability-closeout.md) | 080 — Phase 3.3 #19 observability closeout (no-external-resource part) |
| [081-phase33-20-sqlperf-closeout.md](081-phase33-20-sqlperf-closeout.md) | 081 — Phase 3.3 #20 SQL performance: local closeout (cache re-measure, ordering pool/lock, cache review) |
| [082-phase33-18-independent-review.md](082-phase33-18-independent-review.md) | 082 — Phase 3.3 #18 B3 deploy pipeline: independent review (C stage) |
| [083-phase33-21-exception-renewal.md](083-phase33-21-exception-renewal.md) | 083 — Phase 3.3 #21: Trivy exception renewal and local SEC-02/03 re-check |
| [084-phase33-22-callback-review.md](084-phase33-22-callback-review.md) | 084 — #22: adversarial review of the inbound ECPay callback |
| [085-phase33-codex-review-prompts.md](085-phase33-codex-review-prompts.md) | 085 — Phase 3.3 independent review prompts for Codex |
| [086-trivy-expiry-warning.md](086-trivy-expiry-warning.md) | 086 — Warn in CI before a Trivy exception expires |
| [089-ci-stale-package-cache.md](089-ci-stale-package-cache.md) | 089 — Stale Docker layer cache let fixed Alpine CVEs fail the image gate |
| [090-rag-support-hybrid-and-order-tools.md](090-rag-support-hybrid-and-order-tools.md) | 090 — Support assistant: hybrid retrieval over policies + order-status tools |
| [091-rag-r2-order-tools-review-request.md](091-rag-r2-order-tools-review-request.md) | 091 — Review request: support order tools + optional auth on /api/support/ask (090 R2, critical) |
| [092-timezone-taipei.md](092-timezone-taipei.md) | 092 — Taipei timezone for MySQL, JVM and JDBC (DB-default timestamps were 8 h early) |
| [093-trivy-caddy-2026-12.md](093-trivy-caddy-2026-12.md) | 093 — Trivy exception CVE-2026-78661 (Caddy) renewed to 2026-12-28 (fix on Caddy master, not yet released) |
| [094-closeout-prompts.md](094-closeout-prompts.md) | 094 收尾提示詞（Caddy 以外的剩餘項目，A/B/C 拆段） |
| [095-phase4-5-ops-dashboard.md](095-phase4-5-ops-dashboard.md) | 095 — Phase 4.#5 M4 營運儀表板（管理端 API 與面板） |
| [096-ops-dashboard-indexes.md](096-ops-dashboard-indexes.md) | 096 — Indexes for the ops dashboard queries, and the payment locking regression they would have caused |
| [097-caddy-xcaddy-build.md](097-caddy-xcaddy-build.md) | 097 — Frontend image: Caddy rebuilt with xcaddy (patched x/net and klauspost/compress); Caddy Trivy exception removed |
| [098-full-demo-flow.md](098-full-demo-flow.md) | 098 全專案 demo 流程 |
| [099-full-demo-test-report.md](099-full-demo-test-report.md) | 099 — 全專案 demo 走訪測試報告（無 P1；8 個 P2、10 個 P3） |
| [100-demo-blocking-p2-fixes.md](100-demo-blocking-p2-fixes.md) | 100 — 修正最影響 demo 的 4 個 P2（訪客購物車、demo 付款、商品圖片、手機選單） |
| [101-demo-p2-auth-review-fixes.md](101-demo-p2-auth-review-fixes.md) | 101 — 修正其餘 4 個 P2：舊登入憑證、評論資格、商品名稱、貨到付款 |
| [102-full-demo-retest-report.md](102-full-demo-retest-report.md) | 102 — 全專案 demo 重測報告（8 個 P2 全部修好；無 P1、P2） |
| [103-startup-order-and-demo-doc-fixes.md](103-startup-order-and-demo-doc-fixes.md) | 103 — 修正重測發現的 3 個 P3：啟動順序與過時的 demo 文件 |
| [104-demo-rehearsal-report.md](104-demo-rehearsal-report.md) | 104 — 照 098 腳本彩排完整版與短版（主要操作已驗證，含講解的時間未量；修正 098） |
| [105-unpaid-order-shipping.md](105-unpaid-order-shipping.md) | 105 — 啟用付款時，未付款的訂單不能出貨 |
| [106-demo-p3-small-fixes.md](106-demo-p3-small-fixes.md) | 106 — 修正 demo 報告的 6 個小問題（會員編號、庫存、評論、客服文字、登入失效、退款提醒） |
| [107-order-request-content-check.md](107-order-request-content-check.md) | 107 — 同一個 requestId 換內容再送，回 409 |
| [108-demo-remaining-tests-report.md](108-demo-remaining-tests-report.md) | 108 — 補測 098 剩下的項目（兩個版本連續走完、不重置路徑、第一次建置時間；講解時間仍待講者計時） |
| [109-demo-nextday-ollama-report.md](109-demo-nextday-ollama-report.md) | 109 — 真的跨午夜再 demo，以及接上 Ollama 的 AI 客服（都可行；發現客服庫存過期、新增地址死鎖兩個缺陷） |
| [110-support-live-stock.md](110-support-live-stock.md) | 110 — AI 客服改用資料庫目前的價格與庫存（修正 109 的缺陷 1） |
| [111-address-deadlock.md](111-address-deadlock.md) | 111 — 多個新會員同時新增第一筆收件地址不再死鎖（109 的缺陷 2） |
| [123-support-off-switch.md](123-support-off-switch.md) | 123 — AI 客服可以乾淨關閉（`LLM_PROVIDER=none`；正式 compose 預設關閉，Ollama 改為選用） |
