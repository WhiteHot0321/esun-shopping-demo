# 116 — 正式環境設定檢查與四份 Codex 複審

日期：2027-01-02（Asia/Taipei）。基準：`advanced-v2` @ `3bcfafd`。風險 **Critical**（登入憑證、付款設定）。實作：Claude；審查：Codex（唯讀，不跑測試）。

## Codex 複審結果

| 對象 | 第一輪 | 處理 |
|---|---|---|
| #22 ECPay 回呼（084） | PASS，沒有發現 | 無 |
| #18 正式環境設定（044） | FAIL：P1 `JWT_SECRET` 可以是空白或佔位字串；P2 MySQL root 密碼沒檢查；P2 ECPay 網址與特店編號可填錯 | 本任務修正；root 密碼在 task 117 的 `deploy-vm.sh` 檢查，因為後端刻意拿不到它 |
| #19 監控收尾（080） | FAIL：P2 Grafana 延遲面板包含 `/api/support`，和告警不一致 | task 117 修正 |
| #15 推薦系統（037） | FAIL：P2 `min-support` 可設成 1，會洩漏單一會員的購買紀錄；P2 已刪除會員仍被計入；P3 `RecommendationStrip.vue` 沒處理重複 `productId` | 第一項本任務修正；第二項目前不會發生，因為程式沒有任何刪除會員的路徑（只有停用）；P3 只列出 |

第二輪又找到：`replace-this-with-a-random-…` 這類佔位字串與全 0 的特店編號仍會通過，README 沒寫新規則。已修正。

## 新規則（只在 `prod` profile，啟動時檢查，不印出值）

- `JWT_SECRET`：扣掉前後空白至少 32 bytes、至少 10 種字元、不含 `change`、`secret`、`replace`、`example` 等字樣。`openssl rand` 產生的值不會誤擋（測試用 2,000 個隨機值確認）。
- `DB_PASSWORD`（後端用的帳號）：不可是空白或常見預設值。
- `PAYMENT_PROVIDER=ecpay`：付款網址必須是 `https://payment.ecpay.com.tw`；回呼與返回網址必須是 https；特店編號不可是佔位值，也不可是綠界公開的測試特店，因為它的金鑰任何人都拿得到。
- `ECPAY_ALLOW_STAGE=true`：測試部署才用，允許綠界測試環境。
- `docker-compose.prod.yml`：必填變數沒設就拒絕啟動；補上原本沒傳進後端的 `ECPAY_*`。
- `recommendation.min-support`：程式內最小值固定為 2。

## 和其他工作的關係

Owner 規則決定（2027-01-02）另有「展示模式」，會把模擬付款與綠界測試環境綁在一起。`ECPAY_ALLOW_STAGE` 屬於同一件事，做展示模式時應併入，不要留兩個開關。

## 驗證

- 後端完整測試 494 個，0 失敗，1 略過（第二輪修正之前的版本）；修正後重跑設定檢查、正式 profile 啟動、推薦系統的測試，完整測試由 PR 的 CI 再跑一次。
- Codex 第三輪：PASS，沒有 P1／P2。中途有一次審查誤用了舊的 checkout，結論作廢後用正確的 commit 重審。
