# CLAUDE → CODEX HANDOFF

STATUS: READY_FOR_REVIEW
MODE: REVIEW_ONLY

TASK_ID: 088-C（task 088 的 C 階段：獨立驗收；第二版，baseline 已更新到 `007bb38`——前一版指向已過期的 `2eec09f`，Codex 因基線不符而 BLOCKED，這是提示詞的錯，不是 PR 的問題）
PARENT_TASK_ID: 088（Spring Boot 3.5.16 → 4.1.3 遷移）
PR: WhiteHot0321/esun-shopping-demo#28，head 分支 `claude/spring-boot-4-4d89e7`
BASELINE（審查對象）: head `007bb38`，base `advanced-v2` @ `f678fe6`
  （`007bb38` = `2eec09f` + 一個 commit：作者在另一個 session 跑完兩輪 Codex C 階段檢查後的修正，見 088 §12。本次是全新的第三方視角，不是重複前兩輪）
IMPLEMENTER: Claude Code
REVIEWER: Codex（本提示詞）
RISK: critical（框架大版本升級，牽動訂單死鎖重試、JWT filter、付款回呼、Flyway、Jackson）
WORKLOAD: 中–高。本提示詞只做 C 驗收，不修、不改、不 commit。
DEADLINE: 12/10 go/no-go 前完成（Spring Trivy 例外 12/14 到期；判準見 `docs/tasks/088-spring-boot-4-migration.md` §7.3）

---

## 0. 開始前

1. 先宣告 `MODE: REVIEW_ONLY`。
2. 工作目錄用 `C:\GitHub\esun-shopping\.claude\worktrees\boot4-finish-d1a51f`（已 checkout 在 `2eec09f`、乾淨、作者 session 已結束）。
   先跑 `git rev-parse --short HEAD` 與 `git status --short`，記下 baseline；HEAD 不是 `007bb38` 或不乾淨就停下來回報 `BLOCKED`。
   若 git 因目錄擁有者不同拒絕讀取，可在單次命令用 `git -c safe.directory=<path>`，不要改全域設定。
   **不要**用主 checkout `C:\GitHub\esun-shopping`，也不要在任何 checkout 切分支。
3. 依 AGENTS.md「Codex review-only execution gate」：0 個檔案修改、0 輪修復、不 commit / push / merge、不在 PR 留言。
   審查報告只輸出在對話中，由 owner 轉交。

## 1. 預算（本 ticket 明確放寬 AGENTS.md 預設值，其餘照預設）

| 項目 | 上限 |
|---|---|
| diff / `git show` / `git log` / grep 等唯讀指令 | 不限次數，但只看下方範圍內的路徑，輸出只取相關片段 |
| 完整讀取的核心檔案 | **8 個**（清單見 §3） |
| 測試指令 | **1 個**（見 §5），且只在 CI 證據不足時才跑 |
| 覆蓋率指令 | 0 |
| 檔案修改 | 0 |

## 2. 獨立性

AGENTS.md 要求先從需求與程式推出預期行為，**之後**才讀作者的說明。順序：

1. 只讀需求：`docs/tasks/088-spring-boot-4-migration.md` 的 §4.5（Spring Retry / AOP）、§6（驗收條件）、§7.1（風險）、§7.3（12/10 判準）。
2. 看 diff 與 §3 的核心檔案，寫下你自己的判斷。
3. 最後才讀作者的結果：088 的 §10、§11、**§12（前兩輪 C 階段檢查紀錄與 `007bb38` 的修正）** 和 PR #28 的描述，用它們**核對**，不要拿來取代自己的檢查。
   不要為了證明作者錯而重做 §12 已處理的三項；請確認這三項修正本身正確，並找 §12 **沒有**看到的東西。

## 3. 範圍

看 diff：

```
git diff --stat f678fe6...007bb38
git diff f678fe6...007bb38 -- backend/pom.xml backend/src/main backend/src/main/resources/application.yml .trivyignore.yaml
git diff f678fe6...007bb38 -- backend/src/test        # 只看斷言、註解、@Disabled 的變化
git show 007bb38 --stat                                  # 最後一個 commit：JSON-01 / JSON-02 / LOG-01
```

核心檔案（最多完整讀 8 個）：

1. `backend/pom.xml`
2. `backend/src/main/java/com/esun/shop/service/OrderService.java`（只讀 `@Retryable` / `@Recover` / 重試計數那段，約 50–115 行）
3. `backend/src/main/java/com/esun/shop/EsunShoppingApplication.java`（`@EnableRetry`）
4. `backend/src/test/java/com/esun/shop/service/OrderRetryTest.java`
5. `backend/src/main/java/com/esun/shop/security/JwtAuthFilter.java`
6. `backend/src/test/java/com/esun/shop/config/FlywayAutoConfigurationWiringIntegrationTest.java`
7. `.trivyignore.yaml`
8. 依你的判斷留一個（例如 `RealDeadlockRetryIntegrationTest.java` 或付款回呼的 controller）

明確排除：`frontend/`、RAG 程式（R1 已另外審過，這裡只確認它在 Jackson 3 下有編譯、有跑測試）、文件措辭、與遷移無關的既有問題（發現了就列為 out-of-scope，不展開）。

## 4. 要回答的問題（依風險排序）

**Q1 Spring Retry 執行期相容（最高風險）**
`spring-retry:2.0.13` 是對 Framework 6.2.19 編譯的，現在跑在 Framework 7.0.11 + `spring-boot-starter-aspectj` 上。
- `@EnableRetry` 還在嗎？`@Retryable` 的 AOP proxy 真的套上了嗎？
- 重試和交易的邊界是否不變：每次重試都是新的交易，而不是在同一個已經 rollback-only 的交易裡重試？
- `@Recover` 的分派（4 個）和重試次數（`RetrySynchronizationManager`）是否不變？
- 測試是否證明「重試真的發生」（`shop.orders.lock.retry` > 0、`exhausted` 只記一次），而不是只證明沒有丟例外？

**Q2 版本覆寫與相依樹**
- 舊的版本覆寫（如 `jackson-bom.version`、`tomcat.version`）是否刪乾淨？
- 有沒有「看起來解析成功、實際被降級」的 artifact？
- `spring-webmvc` 是否為 7.0.11？
- 可以跑 `mvn -B -q dependency:tree -Dincludes=org.springframework:*,com.fasterxml.jackson.core:*,tools.jackson.core:*`（唯讀，不算測試指令）。
- Jackson 2 經由 `jjwt-jackson`、`logstash-logback-encoder` 留在 classpath 是已知狀況。請確認 Spring MVC 的 message converter 用的是 Jackson 3。

**Q3 安全路徑**
- `JwtAuthFilter` 的改動是否只是 import / 型別替換？
- 公開路由、401 回應的 JSON 形狀、CORS on auth failure、actuator 和管理埠隔離（`ProductionProfileIntegrationTest`）的行為是否不變？

**Q4 Jackson 3 預設值與 API 契約**
- 作者的 JSON 比對（25 個請求）**沒有涵蓋**付款、優惠券、Redis 路徑。
- 請靜態判斷 Jackson 3 與 Boot 4 的預設值差異會不會改變這些回應或請求的綁定：日期格式與時區、屬性順序、未知欄位、primitive 收到 null、尾端多餘 token。重點是付款回呼的請求綁定和訂單回應。
- 有疑慮就列出，附上會壞的具體輸入。
- `007bb38` 新增了兩個處理：購物車 `quantity` 改成 `@NotNull @Positive Integer`（Jackson 3 對 primitive 收到 null 會失敗），以及把 `spring.jackson.factory.constraints.read.max-string-length` 釘回 20,000,000。
  請確認這兩處沒有改變 3.5.16 的對外行為（錯誤訊息、狀態碼），而且沒有漏掉其他綁定 primitive 的 DTO / request record（付款回呼、優惠券、訂單）。

**Q5 Flyway**
- `spring-boot-starter-flyway` 是否在？
- 接線測試是否真的會在「少了 starter」或「auto-config 被排除」時變紅（看斷言，不用重跑）？
- V1..V3 是否都會執行？

**Q6 測試沒有被削弱**
- 測試 diff 裡有沒有刪掉斷言、加上 `@Disabled` 或 `assumeTrue`、放寬比對條件？
- `@MockBean` → `@MockitoBean` 的替換有沒有改變 mock 的範圍？
- 測試總數是否 ≥ 遷移前（作者回報 389，其中 1 個 skip，是 local-only 的 `RetrievalEvaluationTest`；`007bb38` 之前是 387）？
- `ProdJsonLoggingTest` 新增的「剛好兩個非空行、每行皆為 JSON 物件」斷言是否合理，沒有變成永遠會過？

**Q7 供應鏈 gate**
- `.trivyignore.yaml` 是否只刪了 CVE-2026-47884、CVE-2026-47890？
- Caddy 的 CVE-2026-78661 是否還在，到期日 2026-12-14？
- 檔頭格式是否仍合法？

## 5. 驗證指令（最多 1 個）

先看 CI：`gh pr checks 28`。

- **CI 六個 check 全綠**（含 `backend-test`，在 JDK 17 跑全套）：不必再跑測試，Q1/Q5/Q6 以靜態審查加上 CI 結果判斷。
- **CI 還沒跑完或是紅的**：最多跑下面這一個指令，失敗就停止，不要重跑或修：

```
cd backend && mvn -B test -Djacoco.skip=true -Dsurefire.failIfNoSpecifiedTests=false -Dtest=OrderRetryTest,RealDeadlockRetryIntegrationTest,JwtAuthFilterTest,PaymentIntegrationTest,EcpayPaymentIntegrationTest,FlywayAutoConfigurationWiringIntegrationTest,ProductionProfileIntegrationTest
```

先記下 `java -version`。CI 用 JDK 17；本機若是 21，要在報告裡註明。

## 6. 輸出格式

```text
# CODEX REVIEW — 088-C (PR #28 @ 007bb38)

MODE: REVIEW_ONLY
RESULT: PASS | FAIL | BLOCKED | NEEDS_ARCH_DECISION
BASELINE: HEAD=…, git status at start=…, at end=…（必須相同）
CI: 每個 check 的結果
EVIDENCE TYPES: 靜態審查 / 已執行測試（指令與摘要）/ 未執行 / 環境阻礙

## Answers
Q1 … Q7：每題一到三行結論＋證據（file:line 或指令輸出片段）

## Findings
| # | severity (blocking / non-blocking / nit / out-of-scope) | file:line | 問題 | 具體失敗情境 | 建議 |

## Author claims checked
088 §10/§11 與 PR 描述中的每項主張：confirmed / not confirmed / contradicted

## 12/10 go/no-go input
§7.3 判準 #1–#4，各自：met / not met / unknown，附一句理由
```

`RESULT` 不是 `PASS` 時，報告後面附上 **一份** AGENTS.md 格式的 `# CODEX → CLAUDE CORRECTION TASK`（`TASK_ID: 088-C-fix-1`，`PARENT_TASK_ID: 088`）。只列 blocking 的問題，每項都要有預期行為、證據、允許修改的檔案、驗收條件、一個必跑測試，以及明確的排除範圍。
