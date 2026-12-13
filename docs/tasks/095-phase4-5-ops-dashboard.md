# 095 Phase 4.#5 M4 營運儀表板

日期：2026-12-13（Asia/Taipei）。分支 `feature/phase4-5-ops-dashboard-v2`（從 `advanced-v2` @ `ac11e00` 切）。風險 Low。
執行者 Claude Code，單一寫入者。3C 審查：Codex（見最後一節）。

## 0. 這一項其實已經做過一次

094 與 092 都寫「M4 尚未實作」，但那是只看 `advanced-v2` 的結果。分支 `feature/phase4-5-ops-dashboard`（已 push，沒有 PR、
沒合併）在 2026-10-23 就實作了（`3bdaafc`），2026-11-16 做過唯讀審查（`1a2e847`）。沒有直接沿用那條分支，原因：

1. 基線是 `cd04e78`（Spring Boot 4、092 時區之前）。它假設 DB 存 UTC；092 之後存的是台北牆上時間，直接合併會讓「今日」錯位 8 小時。
2. 分支上另有與 M4 無關的 commit（`828b8aa`、`012e9f1`：個人筆記、skill 文件、`scripts/dev.ps1`、部署提示詞改寫）。
3. 它的 task 檔用 `075`，`advanced-v2` 上的 `075` 是部署提示詞。

做法：只把 `3bdaafc` 的程式與測試移植過來再修正。**舊分支原封不動**，上面的筆記要不要保留由 owner 決定。分支名多了 `-v2`。

## 1. 指標

| 指標 | 定義 | 來源 |
|---|---|---|
| 今日訂單數 | `created_at` 在台北今日且 `order_status <> 'CANCELLED'` | DB |
| 今日營收 | 上列中 `pay_status = PAID` 的 `price`（已扣折扣）加總，`BigDecimal` | DB |
| 待付款訂單 | `PENDING` 且未取消，不限今日（看積壓） | DB |
| 今日付款失敗 | `payment.status = 'FAILED'` 且 `updated_at` 在今日，排除系統自己關閉的原因 | DB |
| 待退款 | `payment.status = 'REFUND_REQUIRED'`，不限今日 | DB |
| 低庫存 | `quantity <= 門檻` 且未軟刪除；最多列 20 項，另回總數 | DB |
| Redis 庫存快取 | `StockCacheService.dependencySnapshot()`，只代表本實例 | 記憶體 |

「今日」不能用 `shop.orders.*` / `shop.payments.*`：Micrometer counter 是 process-local，重啟歸零。
系統關閉原因：`ORDER_CANCELLED`、`SUPERSEDED_BY_RETRY`、`SUPERSEDED_BY_LATE_SUCCESS`（沿用舊版決定 D3；三個字串與寫入端沒有共用常數）。

## 2. 端點與時區

`GET /api/admin/dashboard`：未登入 401、非 ADMIN 403。回應只有聚合值與商品 id／名稱，沒有 email、地址、電話、`creator_id`。
「今日」= `[台北 00:00, 隔日 00:00)`，以 `LocalDateTime` 直接綁進 SQL（092：DB、JVM、JDBC 都是 Asia/Taipei）。
舊版的 `ops.dashboard.storage-zone` 設定已移除。

設定：`ops.dashboard.low-stock-threshold`（5）、`ops.dashboard.cache-ttl-seconds`（15，0 = 關閉）。
DB 數字快取一份、single-flight、失敗不快取；Redis 狀態每次即時讀。各數字是分開的查詢，不是同一交易快照。

## 3. 成本（舊版沒做的 D5）

`bench/sqlperf/seed.sql` 的合成資料（10 萬訂單、9 萬付款、2 千商品；當日 231 筆訂單）、拋棄式 `mysql:8.0`，
`EXPLAIN` 與 `EXPLAIN ANALYZE`（暖查詢 5 次中位數）：

| 查詢 | 存取方式 | 中位數 |
|---|---|---|
| 今日訂單／營收 | 全表掃 `shop_order` | 15.8 ms |
| 待付款 | 全表掃 `shop_order` | 13.1 ms |
| 待退款 | 全表掃 `payment` | 11.9 ms |
| 今日付款失敗 | 全表掃 `payment` | 14.7 ms |
| 低庫存計數／清單 | 全表掃 `product` | 0.34 / 0.46 ms |

合計約 56 ms，15 秒快取下最多每 15 秒一次，現在的規模可接受。全表掃描會隨訂單數線性成長（100 萬訂單估約 0.5 s，未量測）。
**本項不加索引**（需要 migration，超出範圍）。

## 4. 測試

- RED：舊測試原樣跑在現在的基線，`shop_order.created_at` 與 UTC 假設差 `PT7H59M59S`；新增的 HTTP 測試（今日 23:59:59 要算、
  昨日 23:59:59 不算）也失敗。2 failures / 23。
- GREEN：`DashboardWindowTest` 4、`OpsDashboardServiceTest` 7、`OpsDashboardIntegrationTest` 9、`OpsDashboardTimeZoneIntegrationTest` 2，
  共 22/22。
- 全套與前端結果見第 5 節。

## 5. 全套與瀏覽器走查

（待填）

## 6. Follow-up（本項未做）

- `shop_order(created_at)`、`shop_order(pay_status)`、`payment(status, updated_at)` 索引（需 `V4__*.sql` 與 `backend/DB/` 雙路徑）。
- 系統關閉原因抽成共用常數。
- `requireAdmin` 在多個 controller 重複。
- 舊分支 `feature/phase4-5-ops-dashboard` 的無關 commit 去留。
