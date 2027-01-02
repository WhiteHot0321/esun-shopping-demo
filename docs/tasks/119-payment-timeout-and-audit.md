# 119 — 付款逾時、付款稽核、稽核表防竄改

日期：2027-01-02（Asia/Taipei）。基準：`advanced-v2` @ `3bcfafd`。風險 **Critical**（付款、庫存、schema）。實作：Claude；獨立審查：Codex（唯讀）。

## 問題

1. 沒付款的訂單會一直占住庫存與優惠券額度，沒有任何機制釋放。
2. 付款狀態改變（成功、失敗、待退款）只留在 `payment` 表與 log，稽核紀錄看不到；金額不符時，實收金額只寫在 log。
3. 稽核表「只能新增」只靠程式沒有寫 update 方法；有資料庫帳號的人仍可直接改或刪。

## 做法

**付款逾時**（`UnpaidOrderExpiryJob`、`OrderStatusService.cancelUnpaidPastDeadline`）
- `payment.timeout-minutes`（`PAYMENT_TIMEOUT_MINUTES`），**預設 0 = 關閉**，最小 5。預設關閉是因為一打開，過去所有未付款訂單也會被取消，這應由 owner 決定。建議值 60。
- 只取消未付款、金額大於 0、還沒出貨的訂單；`payment.provider=none` 時不執行（沒有人付得了款）。
- 買家剛開啟付款頁時會延後，但最多到兩倍時限，重複開啟付款頁不能無限占住庫存。
- 走和買家取消完全相同的路徑：退庫存、退優惠券、關閉付款嘗試、寫時間軸與稽核。每筆一個交易，拿到訂單鎖後重新判斷，所以多個執行個體可以同時跑。
- 逾時後才收到的付款成功回呼，沿用既有規則記為 `REFUND_REQUIRED`。

**付款稽核**：`PAYMENT_SUCCEEDED`／`PAYMENT_FAILED`／`PAYMENT_REFUND_REQUIRED`，和帳務變更在同一個交易。執行者是 `payment:<provider>`（角色 `SYSTEM`）或取消訂單的人。只記白名單欄位（含實收金額 `receivedAmount`），不記原始回呼內容。開始付款不記，因為 `payment` 表每次嘗試本來就有一列。

**稽核表防竄改**：`V6__audit_log_append_only.sql`（舊鏈 `DB/20_audit_log_append_only.sql`）建立拒絕 UPDATE／DELETE 的 trigger。正式環境的 `esun_app` 沒有 TRIGGER 與 DROP 權限，所以不能移除 trigger，也不能 TRUNCATE。root 仍然可以，這是資料庫權限的極限。

## 併發重點

`lockHeader` 是 join 查詢，它的快照在等到鎖**之前**就建立。等待期間提交的付款或新的付款嘗試，後面的一般讀取看不到。所以逾時判斷先用單表 `FOR UPDATE` 取得訂單鎖；取消時讀取「已付款的嘗試」也用鎖定讀取，並沿用 task 096 的索引提示，鎖定範圍和後面的 UPDATE 相同。兩種情況都有測試。

## 部署注意

- **現有開發資料庫需手動執行** `backend/DB/20_audit_log_append_only.sql`（root，可重複執行）。這次沒有碰 `esun-mysql`。
- 建立 trigger 需要 SUPER，或資料庫開啟 `log_bin_trust_function_creators`。目前 Flyway 以 root 執行所以沒問題；改用託管 MySQL 時要先確認。
- 以後若要清理過期稽核紀錄，必須先由 root 移除 trigger。

## 驗證

- 後端完整測試 496 個：495 個沒有失敗（1 略過），1 個錯誤是 `FlywayAdoptionIntegrationTest` 新增的測試情境寫錯；改正後三個 Flyway 類別 3/3。完整測試由 PR 的 CI 再跑一次。
- 瀏覽器（拋棄式 MySQL，時限 5 分鐘）：未付款訂單自動取消、庫存 7 → 10，買家看到「逾時未付款，系統自動取消」，稽核日誌顯示 `payment-timeout（SYSTEM）`。新標籤沒有前端單元測試。
- Codex 第一輪：FAIL，一個 P2（資料庫先手動跑過 `DB/20` 時 V6 會失敗），已修正並加測試。第二輪 PASS，沒有 P1／P2（靜態審查，沒有執行測試）。
