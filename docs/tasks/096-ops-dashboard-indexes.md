# 096 營運儀表板查詢索引

日期：2026-12-13（Asia/Taipei）。分支 `feature/phase4-5-ops-dashboard-indexes`（從 `advanced-v2` @ `ac11e00` 切）。
風險 **Critical**（改到付款的鎖定語句）。實作 Claude Code（單一寫入者），獨立審查 Codex（見第 6 節）。

起點：095（PR #50）量到待付款、待退款、今日付款失敗三個查詢是全表掃描，加索引需要 migration，留給 owner 另開一項。

## 1. 變更

| 索引 | 服務的查詢 |
|---|---|
| `shop_order.idx_shop_order_pay_status (pay_status, order_status)` | 待付款訂單 |
| `payment.idx_payment_status_updated (status, updated_at)` | 待退款、今日付款失敗 |

- 全新建庫／dev compose：`backend/DB/18_ops_dashboard_indexes.sql`（冪等）。
- Flyway（prod）：`V4__ops_dashboard_indexes.sql`。
- **刻意不改** `01_schema.sql`、`13_payment.sql`、`V1`：01–15 是 Flyway V1 baseline，`FlywayAdoptionConfiguration` 的指紋包含索引。
- `PaymentRepository` 的三句 `UPDATE payment … WHERE order_id = ? AND status = …` 加上 `INDEX(payment idx_payment_order)`（第 2 節）。

## 2. 加索引引出的鎖定回歸（只照需求加索引會出事）

`(status, updated_at)` 也能用在 `closeOpenAttempts` 與 `settleOnCancel` 的條件上。當一張訂單有多筆付款紀錄（重試過），
或某個狀態的列很少（例如新系統的 `SUCCEEDED`），optimizer 會改選它。這是 `UPDATE`，所以會在 **狀態範圍** 上拿 gap lock：

```
index_name                   lock_type  lock_mode  lock_data
idx_payment_status_updated   RECORD     X,GAP      'SUCCEEDED', ...
```

結果是其他訂單無法新增 `INITIATED` 付款；兩個並行的重試（鎖訂單 → 關舊嘗試 → 新增嘗試）互相等待。
兩個 session、兩張不同訂單實測：

| 情況 | 結果 |
|---|---|
| 沒有新索引（基準） | 兩邊成功 |
| 有新索引、沒有 hint | **`ERROR 1213` 死鎖** |
| 有新索引、有 hint | 兩邊成功 |

修正：三句固定走 `idx_payment_order`（optimizer hint；`UPDATE` 單表語法不支援 `FORCE INDEX`）。
`transition`、`markOrderPaid` 在 0 至 2000 筆待付款／`INITIATED` 的分布下都走 `PRIMARY`，未改。
非鎖定的 `findOpenAttempt` 不加 hint。

回歸測試 `PaymentIntegrationTest#closingARetriedOrdersAttemptsDoesNotBlockAnotherOrdersNewAttempt`：修正前紅燈
（`another order could not open a payment attempt`），修正後綠燈。

## 3. 耗時（`EXPLAIN ANALYZE`，暖查詢 5 次中位數）

`bench/sqlperf/seed.sql`（10 萬訂單、9 萬付款）、拋棄式 `mysql:8.0.46`。原 seed 沒有任何待付款／待退款列，付款的
`updated_at` 全是今天，所以另做一組「混合分布」：`CREATED` 訂單改為未付款（15,000）、`INITIATED` 4,500、
`REFUND_REQUIRED` 200、付款時間分散一年（今日失敗 184）。

| 查詢 | 原 seed 前 → 後 | 混合分布 前 → 後 |
|---|---|---|
| 待付款 | 全表掃 13.5 ms → covering range 0.015 ms | 全表掃 14.2 ms → covering range 2.9 ms（結果 15,000） |
| 待退款 | 全表掃 12.0 ms → covering ref 0.010 ms | 全表掃 11.7 ms → covering ref 0.058 ms（結果 200） |
| 今日付款失敗 | 全表掃 14.7 ms → range 4.5 ms（結果 4,500） | 全表掃 14.6 ms → range 0.35 ms（結果 184） |
| 今日訂單／營收 | 0.82 → 0.70 ms（仍走 `idx_shop_order_status`） | 0.81 → 0.76 ms |

待付款與今日失敗的成本現在隨「符合條件的列數」成長，不再隨整張表。

一個附帶的計畫變化：會員訂單列表帶 `payStatus` 篩選時，若全庫沒有任何該狀態的訂單，會改走新索引（立即回 0 列）；
混合分布下仍走 `idx_shop_order_member`。

### EXPLAIN 原始紀錄

```
# 原 seed / pendingPayment / 前
EXPLAIN: table=shop_order | type=ALL | key=NULL | rows=99700 | filtered=5.00 | Extra=Using where
EXPLAIN ANALYZE: -> Table scan on shop_order  (cost=10106 rows=99700) (actual time=0.0353..10.3 rows=100000 loops=1)

# 原 seed / pendingPayment / 後
EXPLAIN: table=shop_order | type=range | key=idx_shop_order_pay_status | rows=2 | filtered=100.00 | Extra=Using where; Using index
EXPLAIN ANALYZE: -> Covering index range scan on shop_order using idx_shop_order_pay_status over (pay_status = 0 AND order_status < 'CANCELLED') OR (pay_status = 0 AND 'CANCELLED' < order_status)  (cost=1.43 rows=2) (actual time=0.0217..0.0217 rows=0 loops=1)

# 原 seed / refundRequired / 前
EXPLAIN: table=payment | type=ALL | key=NULL | rows=87412 | filtered=10.00 | Extra=Using where
EXPLAIN ANALYZE: -> Table scan on payment  (cost=8877 rows=87412) (actual time=0.0452..9.33 rows=90000 loops=1)

# 原 seed / refundRequired / 後
EXPLAIN: table=payment | type=ref | key=idx_payment_status_updated | rows=1 | filtered=100.00 | Extra=Using index
EXPLAIN ANALYZE: -> Covering index lookup on payment using idx_payment_status_updated (status='REFUND_REQUIRED')  (cost=1.1 rows=1) (actual time=0.0094..0.0094 rows=0 loops=1)

# 原 seed / paymentFailures / 前
EXPLAIN: table=payment | type=ALL | key=NULL | rows=87412 | filtered=0.81 | Extra=Using where
EXPLAIN ANALYZE: -> Table scan on payment  (cost=8877 rows=87412) (actual time=0.0384..11.9 rows=90000 loops=1)

# 原 seed / paymentFailures / 後
EXPLAIN: table=payment | type=range | key=idx_payment_status_updated | rows=4500 | filtered=73.00 | Extra=Using index condition; Using where
EXPLAIN ANALYZE: -> Index range scan on payment using idx_payment_status_updated over (status = 'FAILED' AND '2026-12-13 00:00:00.000' <= updated_at < '2026-12-14 00:00:00.000')

# 混合分布 / pendingPayment / 前
EXPLAIN: table=shop_order | type=ALL | key=NULL | rows=99728 | filtered=5.00 | Extra=Using where
EXPLAIN ANALYZE: -> Table scan on shop_order  (cost=10109 rows=99728) (actual time=0.0314..10.4 rows=100000 loops=1)

# 混合分布 / pendingPayment / 後
EXPLAIN: table=shop_order | type=range | key=idx_shop_order_pay_status | rows=29581 | filtered=100.00 | Extra=Using where; Using index
EXPLAIN ANALYZE: -> Covering index range scan on shop_order using idx_shop_order_pay_status over (pay_status = 0 AND order_status < 'CANCELLED') OR (pay_status = 0 AND 'CANCELLED' < order_status)  (cost=6653 rows=29581) (actual time=0.0282..1.57 rows=15000 loops=1)

# 混合分布 / refundRequired / 前
EXPLAIN: table=payment | type=ALL | key=NULL | rows=86425 | filtered=10.00 | Extra=Using where
EXPLAIN ANALYZE: -> Table scan on payment  (cost=8779 rows=86425) (actual time=0.0385..8.77 rows=90000 loops=1)

# 混合分布 / refundRequired / 後
EXPLAIN: table=payment | type=ref | key=idx_payment_status_updated | rows=200 | filtered=100.00 | Extra=Using index
EXPLAIN ANALYZE: -> Covering index lookup on payment using idx_payment_status_updated (status='REFUND_REQUIRED')  (cost=23.3 rows=200) (actual time=0.0153..0.0499 rows=200 loops=1)

# 混合分布 / paymentFailures / 前
EXPLAIN: table=payment | type=ALL | key=NULL | rows=86425 | filtered=0.81 | Extra=Using where
EXPLAIN ANALYZE: -> Table scan on payment  (cost=8779 rows=86425) (actual time=0.0374..11.1 rows=90000 loops=1)

# 混合分布 / paymentFailures / 後
EXPLAIN: table=payment | type=range | key=idx_payment_status_updated | rows=184 | filtered=73.00 | Extra=Using index condition; Using where
EXPLAIN ANALYZE: -> Index range scan on payment using idx_payment_status_updated over (status = 'FAILED' AND '2026-12-13 00:00:00.000' <= updated_at < '2026-12-14 00:00:00.000')
```

## 4. 建庫與升級

| 路徑 | 驗證 |
|---|---|
| 全新建庫（`backend/DB` 整個掛進 initdb，同 compose） | 20 支 SQL 依序執行，兩個索引存在 |
| 既有資料庫（先只有 01–17，再手動套 18 兩次） | 兩次 exit 0，索引與全新建庫一致，資料筆數不變 |
| 10 萬筆資料上套用 18 | 成功（即第 3 節的量測） |
| Flyway 空庫、舊鏈 adopt 後套 V4、舊鏈 01–18 三者索引一致 | `FlywayAdoptionIntegrationTest` |

**既有 dev volume 不會重跑 initdb**，要手動套一次 `18_ops_dashboard_indexes.sql`（README 已註明）。沒套也能正常執行，
hint 指向的是本來就有的 `idx_payment_order`。

## 5. 測試

- RED：第 2 節的回歸測試在加 hint 前失敗。
- 加 hint 後 `PaymentIntegrationTest` 20/20、`Flyway*` 3/3。
- 全套 `mvn -B clean test`：428 tests / 0 failures / 1 skipped（本機限定的 eval），JaCoCo 門檻通過，6:08。

## 6. 獨立審查（Codex，唯讀）

第 1 輪（`codex exec --sandbox read-only`，未 commit 的工作樹）：**PASS**，沒有 P1／P2。
確認：三條建庫／升級路徑索引一致、01–15 legacy adoption 仍可 baseline 後套 V2–V4、鎖定順序維持先 order 後 payment。
P3（不修）：hint 依賴 `idx_payment_order` 這個名稱，移除或改名時會被忽略（第 7 節，由回歸測試守住）。

## 7. 取捨與未做

- 兩個索引增加 `shop_order` 寫入與 `payment` 狀態轉換的維護成本；沒有量寫入端的影響。
- hint 把這三句的索引寫死；日後改名或移除 `idx_payment_order` 時 MySQL 只會給 warning 並忽略 hint，靠回歸測試擋。
- 095（PR #50）第 6 節的「需 owner 決定」索引項目與 `OpsDashboardService` 註解裡的「unindexed」字樣，兩個 PR 都合併後要更新。
