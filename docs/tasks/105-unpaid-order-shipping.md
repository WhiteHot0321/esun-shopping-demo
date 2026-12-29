# 105 — 未付款的訂單不能出貨

分級：Critical（訂單與付款狀態）。分支 `fix/105-unpaid-order-shipping`，2026-12-29。

## Task
啟用付款時，未付款的訂單不能標記為「已出貨」。

## Problem
賣家和管理員可以把未付款的訂單一路確認、出貨、送達（099、102 的「待決定」）。

## Root Cause
`OrderStatusService` 只檢查訂單狀態機，沒有看付款狀態。035 當時刻意保留，用來支援貨到付款；但 101 之後，付款政策與 FAQ 都寫明不支援貨到付款，規則互相矛盾。

## Solution
- `CONFIRMED → SHIPPED` 前檢查付款；未付款回 409「訂單尚未付款，無法出貨」。賣家和管理員都適用。
- 賣家端的 `allowedActions` 不再包含 `SHIPPED`，並多回傳 `awaitingPayment`；畫面顯示「買家尚未付款，付款後才能出貨」。
- 不擋的情況：
  - `payment.provider=none`：沒有人能付款，擋了會讓所有訂單卡住。
  - 訂單金額為 0：沒有東西要付。
  - 規則上線前就已出貨的未付款訂單：仍可標記「已送達」。
- 只有 `PAID` 算已付款。舊資料可能留下的 `SHIPPED`（2）或不明的付款狀態一律當作未付款；這種訂單買家無法再付款，只能取消。
- 「確認訂單」不受影響。

## Engineering Concept
跨兩個狀態機（訂單、付款）的規則要在同一個列鎖內檢查。出貨與付款回呼都先鎖 `shop_order` 那一列，所以出貨時讀到的付款狀態一定是最新的。

## Test Result

| 檢查 | 結果 |
|---|---|
| `mvn test -Dtest=PaymentIntegrationTest,OrderStatusIntegrationTest`（Testcontainers MySQL） | 31 個，0 失敗 |
| 把付款檢查關掉再跑 `PaymentIntegrationTest` | 2 個新測試失敗，證明測試有效 |
| 付款交易還沒提交時出貨 | 出貨會等待列鎖，付款提交後成功（`shippingWaitsForAPaymentInProgressAndSeesIt`） |
| 前端 `npx vitest run` | 126 個全過 |

完整後端測試與 JaCoCo 門檻由 CI 執行。沒有用瀏覽器走過畫面。

Codex 審查第 1 輪：FAIL，1 個 P2（舊的付款狀態會繞過檢查）與 1 個 P3（缺少驗證紀錄），都已修正。

Codex 審查第 2 輪：PASS。留 2 個 P3：舊資料的特殊付款狀態會顯示「等待付款」但其實無法付款；併發測試在執行緒延遲超過 1 秒時可能沒測到鎖競爭。

## Trade-offs
- 執行中把付款從 `none` 改為啟用後，先前未付款的訂單也會被擋，買家要先付款。
- 沒有逾期未付款自動取消；未付款的訂單會停在「已確認」，由買家或賣家取消。

## Next Step
無。
