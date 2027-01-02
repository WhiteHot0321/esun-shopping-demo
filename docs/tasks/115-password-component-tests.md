# 115 — 測試缺口盤點與密碼元件測試

日期：2027-01-02（Asia/Taipei）。基準：`advanced-v2` @ `3bcfafd`。風險 Low（只新增前端測試，沒有改元件）。

先把「未完成事項」報告列的缺口逐項對照現有測試，多數已經有了：

| 缺口 | 現況 | 證據 |
|---|---|---|
| 批次下架／補貨 | 已有 | `ProductManagementIntegrationTest.bulkOperationsAreAllOrNothingAndNeverTouchForeignProducts`（真實 MySQL，全有或全無、別人的商品、重複與空清單）、`RedisProductSyncIntegrationTest.bulkRestockIsAppliedToEveryProduct`、`AuditLogIntegrationTest.bulkOperationsWriteOneRowPerProductAndRollBackTogether`、`ProductManagement.spec.js` 3 個 |
| 重試未確認訂單 | 已有 | `checkout.test.js` 3 個；`App.spec.js`「retries a lost response with the original request…」與「blocks an ambiguous-checkout retry…」從畫面按「重試未確認訂單」；後端 `OrderIdempotencyIntegrationTest` |
| 重設連結 30 分鐘過期 | 已有 | `PasswordResetTokenExpiryTimezoneIntegrationTest`（真的走發行流程，檢查 30 分鐘、過期 1 分鐘被拒、剩 5 分鐘可用） |
| 優惠券總量用完 | 已有 | `CouponIntegrationTest.concurrentCheckoutsCannotExceedTheTotalQuota`（12 人同時搶 3 張，其餘 409，不扣庫存）、`CouponServiceTest` |
| 忘記密碼（`AuthPanel.vue`） | **沒有** → 補 5 個 | `AuthPanel.spec.js` |
| 重設密碼（`ResetPasswordView.vue`） | **沒有** → 補 7 個 | `ResetPasswordView.spec.js` |
| 修改密碼（`ChangePasswordPanel.vue`） | 只有成功與被拒 → 補 4 個 | `ChangePasswordPanel.spec.js` |

新測試涵蓋：欄位驗證與焦點、送出內容、連按兩次只送一次、連結缺少 token、連結過期後可以再試、忘記密碼不透露帳號是否存在。

## 驗證

`npm test`：`node:test` 3 個、Vitest 154 個全過（原本 138 個）。
