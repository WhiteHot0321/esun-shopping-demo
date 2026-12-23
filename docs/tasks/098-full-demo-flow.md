# 098 全專案 demo 流程

日期：2026-12-23（Asia/Taipei）。基線：`advanced-v2` @ `1e266f2`。風險 Low（只有文件，沒有改程式碼）。

這份文件由讀程式碼與文件寫成，**寫的時候沒有啟動任何服務**。畫面文字、狀態與計算規則都對照過原始碼；只能靠實際操作確認的部分標「待實測」，集中列在第 7 節。實測結果另見 `099-full-demo-test-report.md`（由另一個 session 撰寫）。

**一頁版**

1. 用 demo 堆疊加一個本機 override 檔（第 2.1 節）。**只用 `docker-compose.demo.yml` 時不能付款**，按「前往付款」會回 503。
2. 開四個互相隔離的瀏覽器視窗：賣家、買家、管理員、買家二。
3. 故事主線：賣家上架 → 買家用券下單 → 付款失敗再成功 → 賣家出貨 → 評論與推薦 → 管理員看儀表板、停用帳號、查稽核 → AI 客服。
4. 短版約 5 分鐘，完整版約 19 分鐘。

---

## 1. 對象與要傳達的事

**對象**：看得懂後端概念的技術觀眾（工程師、技術主管）。非技術觀眾用短版，略過「工程重點」。

**一句話**：這個專案從一份購物車實作題開始，後來變成練習「交易正確性」的作品。功能是載體，重點是出錯時資料仍然正確。

demo 要證明三件事：

| 要證明的事 | 用哪一段證明 |
|---|---|
| 錢和庫存不會算錯 | 最後一件商品搶購、重送訂單、付款失敗重付 |
| 不信任客戶端 | 價格、折扣、付款狀態、身分都由伺服器決定 |
| 出事能處理、能追查 | 停用帳號立即失效、稽核日誌、儀表板 |

主動說明的限制：沒有部署到真實主機；ECPay 真實付款與回呼尚未驗證（見 [project-state.md](../project-state.md)）。

### 兩個版本

| | 短版（約 5 分鐘） | 完整版（約 19 分鐘） |
|---|---|---|
| 步驟 | 0、1、2、3、6、8、10 的精簡版 | 0 到 10 全部 |
| 視窗 | 賣家、買家、管理員 | 再加買家二與 Swagger |

**短版省略**：搶購最後一件（步驟 4）、重送訂單（步驟 5）、評論與推薦（步驟 7）、AI 客服（步驟 9）。前兩項是最有力的工程證據，所以短版收尾要口頭帶過，並指出有自動測試。

短版時間分配：開場 30 秒 → 上架 40 秒 → 用券下單 60 秒 → 付款失敗再成功 40 秒 → 出貨 30 秒 → 儀表板與停用帳號 60 秒 → 稽核 25 秒 → 收尾 15 秒。

時間都是估計，彩排後再修正（待實測）。

---

## 2. 事前準備

### 2.1 啟動哪個堆疊

用 `docker-compose.demo.yml`（MySQL + 後端 + 前端，不用 `.env`）。

它沒有設定 `PAYMENT_PROVIDER`，後端預設是 `none`（[application.yml](../../backend/src/main/resources/application.yml)），所以付款要靠一個 override 檔打開沙盒模式。檔案放在 repo 外，不要提交：

```powershell
@'
services:
  backend:
    environment:
      PAYMENT_PROVIDER: sandbox
      PAYMENT_CALLBACK_SECRET: ${DEMO_PAYMENT_CALLBACK_SECRET:?set DEMO_PAYMENT_CALLBACK_SECRET first}
'@ | Out-File -Encoding ascii "$HOME\esun-demo.override.yml"
```

每開一個新的終端機都要先產生一次隨機簽章金鑰（沙盒要求至少 16 字元）：

```powershell
$env:DEMO_PAYMENT_CALLBACK_SECRET = [guid]::NewGuid().ToString('N')
```

在 repo 根目錄啟動。**前一天**先跑一次，讓映像建好：

```powershell
docker compose -f docker-compose.demo.yml -f "$HOME\esun-demo.override.yml" up -d --build
```

確認三個服務都在執行，且 mysql、backend 顯示 healthy：

```powershell
docker compose -f docker-compose.demo.yml ps
```

已確認：兩個檔案合併後 `docker compose config` 解析成功，沒設金鑰時會直接報錯。實際啟動待實測。README 寫約 3 分鐘，但第一次建置要下載依賴並編譯 Caddy，可能更久（待實測）。

| 項目 | 網址 |
|---|---|
| 商城 | http://localhost:8080 |
| Swagger UI | http://localhost:8081/swagger-ui.html |

一律用 `localhost`，不要混用 `127.0.0.1`：瀏覽器把兩者當成不同網站，登入狀態不共用。

### 2.2 四個隔離的視窗

登入 token 存在瀏覽器的 localStorage（[api.js](../../frontend/src/api.js)）。**同一個瀏覽器的兩個分頁會共用身分**：第二個分頁登入後，第一個分頁畫面仍是舊帳號，請求卻用新帳號送出。所以要隔離：

| 視窗 | 開法 | 帳號 |
|---|---|---|
| W1 賣家 | Chrome 一般視窗 | `demo-seller@example.com` |
| W2 買家 | Edge 一般視窗 | `demo-buyer@example.com` |
| W3 管理員 | Chrome 無痕視窗 | `demo-admin@example.com` |
| W4 買家二 | Edge InPrivate 視窗 | `demo-buyer2@example.com` |

另外需要 `demo-buyer3@example.com`，只在準備推薦資料時用：在 W4 登入它，做完登出，再換成買家二。

### 2.3 帳號與角色怎麼來

- 註冊畫面**只會產生買家**。INSERT 沒有寫角色，資料庫預設 `BUYER`（[AuthService.java](../../backend/src/main/java/com/esun/shop/service/AuthService.java)、[04_member.sql](../../backend/DB/04_member.sql)）。
- 系統沒有內建管理員，也沒有自助升級的入口。**第一位管理員要直接改資料庫**。
- 之後的角色都由管理員在「會員管理」調整。

步驟：

1. 在對應視窗用「註冊」建立上面五個帳號（密碼至少 8 碼，自己保管，不要寫進 repo）。註冊後會自動登入。
2. 把管理員帳號升級。密碼由容器內的環境變數提供，不會出現在指令裡：

   ```powershell
   "UPDATE member SET role='ADMIN', token_version=token_version+1 WHERE email='demo-admin@example.com'; SELECT ROW_COUNT();" | docker compose -f docker-compose.demo.yml exec -T mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD exec mysql -uroot esun_shop'
   ```

   應該顯示 `1`。引號與管線傳遞已用替代 shell 驗證，對真實容器執行待實測。
3. W3 重新登入。角色寫在 JWT 裡，不重新登入不會生效。上方應出現「營運儀表板、優惠券管理、會員管理、稽核日誌」。
4. W3 進「會員管理」，把 `demo-seller@example.com` 改為「賣家」。W1 重新登入，應出現「我的商品管理」與「訂單管理」。

直接改資料庫的那一次不會留下稽核紀錄；第 4 步從畫面操作的會。

### 2.4 事先建立的資料

資料庫初始只有 3 項商品（P001 到 P003）和 3 筆舊訂單。這些商品的建立者是 `legacy`，**賣家不能管理它們，含有它們的訂單也只有管理員能改狀態**，所以主線要用賣家自己的商品。

| 順序 | 視窗 | 建立什麼 | 用途 |
|---|---|---|---|
| 1 | W1 賣家 | `S001` 手沖咖啡壺，1200，庫存 20 | 主線第二項商品、推薦的錨點 |
| 2 | W1 賣家 | `S002` 手工咖啡豆，450，庫存 30 | 推薦結果、重送訂單示範 |
| 3 | W1 賣家 | `S003` 限量馬克杯，600，**庫存 1** | 搶購最後一件 |
| 4 | W3 管理員 | 優惠券 `DEMO10`：百分比 10、上限 200、最低消費 1000、總量 10、每人 3 次，開始時間填昨天，到期填下個月 | 用券下單 |
| 5 | W2、W4、買家三 | 各新增一筆收件地址，**勾選「設為預設地址」**，全部用假資料 | 結帳必填；步驟 5 靠預設地址 |
| 6 | W4 與買家三 | 各下一張訂單：`S001` × 1 加 `S002` × 1，並用沙盒付款成功 | 推薦需要至少 2 位不同買家 |
| 7 | Swagger | 用 W2 的帳號登入取得 token，按 Authorize 貼上 | 步驟 5。事先做，避免當場露出密碼 |

`S010` 旅行保溫瓶（890，庫存 10）**留到現場上架**，不要先建。

商品名稱不要用 `'`、`"`、`<`、`>`。後端會先轉成 HTML 實體再存（[ProductService.java](../../backend/src/main/java/com/esun/shop/service/ProductService.java) 的 `escapeHtml`），畫面會顯示成 `&#39;` 這種字。

### 2.5 重置

清空資料庫與上傳的圖片，**無法復原**：

```powershell
docker compose -f docker-compose.demo.yml down -v
```

然後重做 2.1 的啟動與 2.3、2.4。compose 專案名固定為 `esun-shopping-demo`，同一台機器只能有一份，所以執行前先確認沒有別人正在用。

不想重置時，彩排後改用新的商品編號（例如 `S011`），並替 `S003` 補貨 1 件。已下架的商品編號也不能重複使用。

---

## 3. 流程（一個故事）

> 一位賣家上架新商品，一位買家用優惠券買下它。付款先失敗、再成功。賣家出貨，買家留下評論。最後管理員檢查今天的營運，處理一個有問題的帳號。

標「短」的步驟短版也要做。畫面**不會自動更新**，每次切換視窗都要照指示重新整理。

### 步驟 0：開場（1.5 分鐘，短版 30 秒）

- **誰／操作**：講者。開 README 的架構圖（[architecture.svg](../architecture.svg)）與商城首頁。
- **觀眾看到**：三層架構與商品列表。
- **說**：「功能你們都看過，今天看的是同時搶購、重複送出、付款失敗時，資料還對不對。」
- **工程重點**：Vue 透過 REST 與 JWT 呼叫 Spring Boot，MySQL 是庫存與金額的最終依據。依據：[README 設計決策](../../README.md#設計決策)。

### 步驟 1：賣家上架商品（短，1.5 分鐘）

- **誰／操作**：W1 賣家。「我的商品管理」輸入 `S010`、旅行保溫瓶、890、10，按「新增商品」。
- **觀眾看到**：提示「商品新增成功」，表格多一列。W2 按「重新整理」後出現新商品。
- **說**：「賣家只看得到、也只能改自己的商品，這個檢查在後端。」
- **工程重點**：擁有者取自 JWT，不接受客戶端指定；商品與稽核紀錄在同一個交易寫入，一起成功或一起取消。依據：[ProductService.java](../../backend/src/main/java/com/esun/shop/service/ProductService.java)、[031](031-seller-product-management.md)、[034](034-audit-log.md)。

### 步驟 2：買家用優惠券下單（短，2.5 分鐘）

- **誰／操作**：W2 買家。`S010` × 1、`S001` × 1。購物車輸入 `demo10`，按「套用」，再按「建立訂單」。
- **觀眾看到**：總金額 NT$2,090、折抵 NT$200、應付 NT$1,890。打九折本來是折 209，被上限壓成 200。接著顯示訂單編號。
- **說**：「前端只送優惠碼，折多少由伺服器算；送出訂單時會鎖住優惠券再驗一次。」
- **工程重點**：
  - 優惠券用資料列鎖，並發結帳不會超發。依據：[CouponService.java](../../backend/src/main/java/com/esun/shop/service/CouponService.java) 的 `redeem`、[036](036-coupon-system.md)、`CouponIntegrationTest`。
  - 「會員編號」欄位可以改，但結帳請求不會送出它，後端只認 JWT。依據：[CartController.java](../../backend/src/main/java/com/esun/shop/controller/CartController.java)。

### 步驟 3：付款先失敗、再成功（短，2 分鐘）

- **誰／操作**：W2 買家。「我的訂單」→「前往付款」→「模擬付款失敗」→「重新付款」→「模擬付款成功」。
- **觀眾看到**：標記依序為「未付款」、「付款失敗」、「已付款」。
- **說**：「這是沙盒，不是真的刷卡。買家不能自己宣稱已付款，只有驗證過簽章的回呼能改付款狀態。」
- **工程重點**：
  - 模擬結果會先簽章，再走一般回呼的同一個處理程式：驗簽、比對金額、鎖訂單、更新狀態。重複回呼不會重複入帳。
  - 依據：[PaymentCallbackService.java](../../backend/src/main/java/com/esun/shop/service/PaymentCallbackService.java)、[035](035-payment-integration.md)、`PaymentIntegrationTest`。
  - 值得一提：審查時發現 ECPay 欄位名稱只差大小寫就能繞過驗證，已修正並有回歸測試。依據：[084](084-phase33-22-callback-review.md)。

### 步驟 4：兩個人搶最後一件（2 分鐘）

- **誰／操作**：
  1. W2 與 W4 都先按「重新整理」，各把 `S003` × 1 放進購物車。
  2. W4 先按「建立訂單」。
  3. W2 **不要重新整理**，直接按「建立訂單」。
- **觀眾看到**：W4 成功。W2 顯示「商品庫存不足: S003」，接著提示購物車已自動調整，商品從列表消失。
- **說**：「W2 的畫面還寫著剩一件。畫面可以過期，資料庫不能賣超過。」
- **工程重點**：
  - 扣庫存是有條件的 UPDATE（`quantity >= 購買量`），同一瞬間搶購時輸的一方整筆取消，不留下半張訂單。多項商品按編號排序加鎖，仍死鎖時自動重試。
  - 依據：[03_stored_procedures.sql](../../backend/DB/03_stored_procedures.sql)、[OrderTransactionService.java](../../backend/src/main/java/com/esun/shop/service/OrderTransactionService.java)、`OrderConcurrencyIntegrationTest`、`HighConcurrencyOrderIntegrationTest`、`RealDeadlockRetryIntegrationTest`。
  - 誠實說明：手動操作有先後，示範的是「過期畫面被擋下」。真正的同時搶購由上列測試證明。

### 步驟 5：同一筆訂單送兩次（1.5 分鐘）

- **誰／操作**：Swagger（已用 W2 身分授權）。`POST /api/orders` 貼上下面內容，**按兩次 Execute**。`requestId` 用 `[guid]::NewGuid().ToString()` 事先產生，必須小寫。

  ```json
  {
    "requestId": "換成事先產生的 UUID",
    "items": [{ "productId": "S002", "quantity": 1 }]
  }
  ```

- **觀眾看到**：兩次都是 200，`orderId` 相同。回商城重新整理，`S002` 庫存只少 1。
- **說**：「網路逾時後重送很正常。同一次結帳用同一個識別碼，伺服器就認得它已經處理過。」
- **工程重點**：
  - `requestId` 是資料表主鍵，和訂單在同一個交易寫入；交易失敗時識別碼也一起取消，可以重試。
  - 依據：[003](003-phase25a-idempotency.md)、`OrderIdempotencyIntegrationTest`（20 個相同請求只建立一張訂單）。前端對應邏輯在 [checkout.js](../../frontend/src/checkout.js)。
  - 有時間再加：回應標頭的 `X-Correlation-Id` 可對應後端日誌（[CorrelationIdFilter.java](../../backend/src/main/java/com/esun/shop/monitoring/CorrelationIdFilter.java)）。

### 步驟 6：賣家處理訂單（短，1.5 分鐘）

- **誰／操作**：W1 賣家。「訂單管理」找到步驟 2 的訂單，依序按「確認訂單」、「標記出貨」、「標記送達」。W2 關閉再打開「我的訂單」。
- **觀眾看到**：狀態由「待確認」變「已確認」、「已出貨」、「已送達」，時間軸逐筆增加。出貨後，買家的「取消訂單」按鈕消失。
- **說**：「能按哪些按鈕由後端決定，前端不自己判斷。」
- **工程重點**：狀態機加列鎖，買家取消和賣家出貨同時發生時只會成功一個。混合多位賣家的訂單，單一賣家不能改狀態。依據：[OrderStatus.java](../../backend/src/main/java/com/esun/shop/model/OrderStatus.java)、[OrderStatusService.java](../../backend/src/main/java/com/esun/shop/service/OrderStatusService.java)、[033](033-order-status-flow.md)。

### 步驟 7：評論與推薦（1.5 分鐘）

- **誰／操作**：W2 買家。
  1. `S010` 按「查看評論」，選 5 星，寫一句話，按「送出評論」。
  2. `S001` 按「查看評論」，往下看推薦區塊。
- **觀眾看到**：`S010` 變成 ★ 5.0（1 則）。`S001` 下方的「買過「手沖咖啡壺」的人也買了」出現 `S002`，標籤是「常被一起購買」。
- **說**：「推薦來自真實訂單。至少兩位不同買家才會顯示，避免從公開清單反推某個人買了什麼。」
- **工程重點**：
  - 只有買過的人能評論，一人一則由資料庫唯一約束保證。依據：[028](028-product-reviews-system.md)、`ProductReviewIntegrationTest`。
  - 推薦用 SQL 統計，公開清單快取 30 秒；本機量測熱門商品的重複查詢 p50 約從 380 ms 降到 1.8 ms。依據：[037](037-recommendation-system.md)、[071](071-phase33-20-recommendation-cache.md)。

### 步驟 8：管理員檢查營運（短，2.5 分鐘）

- **誰／操作**：W3 管理員。
  1. 「營運儀表板」，按「重新整理」。
  2. 「會員管理」，把 `demo-buyer2@example.com` 停用。
  3. 切到 W4，按「我的訂單」。短版沒有開 W4，改為停用 W2 的買家。
  4. 回 W3 重新啟用該帳號，再開「稽核日誌」。
- **觀眾看到**：
  - 儀表板有今日訂單、營收、付款失敗 1 筆、低庫存 `S003`（剩 0）與 `P001`（剩 5）；Redis 顯示「未啟用」。
  - W4 立刻被登出，提示「登入已失效，請重新登入」；再登入會顯示「此帳號已停用，請聯絡管理員」。
  - 稽核列出誰、何時、改了什麼，以及變更前後的值。
- **說**：「JWT 原本發出去就收不回來。這裡每個請求都核對版本號，所以停用立刻生效，不必等 token 過期。」
- **工程重點**：
  - 停用或改角色會增加 `token_version`。不能停用自己，也不能移除最後一位管理員。依據：[JwtAuthFilter.java](../../backend/src/main/java/com/esun/shop/security/JwtAuthFilter.java)、[074](074-phase4-3-member-admin.md)、`MemberAdminIntegrationTest`。
  - 儀表板快取 15 秒。加索引時發現付款更新會因此死鎖，已修正並加上回歸測試。依據：[095](095-phase4-5-ops-dashboard.md)、[096](096-ops-dashboard-indexes.md)。
  - 稽核涵蓋商品、訂單狀態、評論審核、優惠券與會員。**付款和登入不在稽核範圍內**，付款紀錄在 `payment` 資料表。

儀表板數字對照（由查詢邏輯推算，待實測）。條件是資料庫在 demo 當天建立、2.4 已完成、步驟 1 到 6 照做：

| 指標 | 準備完成後 | 步驟 6 之後 |
|---|---|---|
| 今日訂單數 | 5 | 8 |
| 今日營收 | NT$103,700 | NT$105,590 |
| 待付款訂單 | 1 | 3 |
| 今日付款失敗 | 0 | 1 |

初始的 3 筆舊訂單會用「建立資料庫的時間」當成訂單時間。資料庫若是前一天建立的，今日訂單數與營收不會包含它們。

### 步驟 9：AI 客服（1.5 分鐘）

- **誰／操作**：W2 買家。右下角「AI 客服」，點「怎麼申請退換貨？」。
- **觀眾看到**：demo 堆疊沒有模型，所以顯示「AI 客服服務暫時無法使用，請稍後再試」與「重新詢問」。接著改看第 4 節的替代方案。
- **說**：「模型掛了只影響客服，商店照常運作。有模型時，它只能查登入者自己的訂單，而且只能讀。」
- **工程重點**：會員身分由伺服器綁定，模型就算傳別人的 Email 也會被忽略；查別人的訂單與查不存在的訂單，回覆相同。依據：[SupportService.java](../../backend/src/main/java/com/esun/shop/service/SupportService.java)、[090](090-rag-support-hybrid-and-order-tools.md)、`SupportOrderToolsIntegrationTest`。

### 步驟 10：收尾（短，1 分鐘）

- **操作**：開 GitHub Actions 的 `advanced-v2` 執行結果與 [project-state.md](../project-state.md)。
- **說**：「剛才示範的後端規則都有自動測試，用真實的 MySQL 跑。還沒做到的也寫在這裡：真實主機部署，以及 ECPay 的真實付款。」
- **工程重點**：Testcontainers 整合測試、映像漏洞掃描、例外必須有到期日。依據：[README](../../README.md)、[039](039-cicd-automation.md)、[097](097-caddy-xcaddy-build.md)。

### 選做：取消已付款的訂單（1 分鐘）

W4 把步驟 4 的 `S003` 訂單付款成功，再按「取消訂單」。儀表板的「待退款」變 1，`S003` 庫存回到 1。說明：系統只**標記**待退款，不會自動退款。要做的話放在步驟 8 之前，上表的步驟 6 數字也會跟著改變。

---

## 4. Demo 堆疊做不到的事

| 做不到 | 原因 | 替代方案 |
|---|---|---|
| **付款（預設設定）** | demo compose 沒有設定付款供應商，回 503 | 用 2.1 的 override 開沙盒 |
| **真實 ECPay 付款** | 需要公開網址接收回呼，而 Tailscale Funnel 已關閉且要維持關閉；付款也必須由本人操作 | 沙盒示範同一套入帳邏輯，再開 `EcpayPaymentIntegrationTest` 與 [035](035-payment-integration.md) 的紀錄：送出的表單曾被 ECPay 測試站接受，真實回呼尚未收過。[072](072-phase33-22-ecpay-stage-runbook.md) 需要 Funnel，是否執行由本人另外決定 |
| **AI 客服** | 沒有 Ollama，且關閉索引 | 見下方三個方案 |
| **Redis 預扣庫存與降級** | 沒有 Redis，開關預設也是關閉 | 儀表板顯示「未啟用」，說明庫存仍由資料庫保證；證據用 [013 演練紀錄](013-phase25-outage-drill-result-zh.md) 與 `RedisLiveOutageIntegrationTest` |
| **監控、HTTPS、Flyway** | 只在正式環境的 compose | 開 [架構圖](../architecture.svg) 與 [事故手冊](../runbook-incident.md) 說明 |
| **買家看到商品圖片** | 目錄卡片沒有顯示圖片，只有賣家的管理表格有縮圖 | 不要承諾買家看得到圖片 |
| **寄出重設密碼信** | 沒有寄信服務，重設權杖只寫在後端日誌 | 不示範，也不要在投影時打開那段日誌 |

**AI 客服的三個方案**，依穩定度排序：

1. **看降級，再看紀錄**：照步驟 9 顯示錯誤訊息，然後開 [090](090-rag-support-hybrid-and-order-tools.md) 的實測表。最穩，建議當預設。
2. **事先錄影**：在方案 3 可用時錄一段登入後詢問訂單的過程。
3. **接本機 Ollama**：需要已下載 `qwen3:8b` 與 `bge-m3`。把 override 檔改成下面這樣（多最後兩行），再重新執行 2.1 的啟動指令：

   ```yaml
   services:
     backend:
       environment:
         PAYMENT_PROVIDER: sandbox
         PAYMENT_CALLBACK_SECRET: ${DEMO_PAYMENT_CALLBACK_SECRET:?set DEMO_PAYMENT_CALLBACK_SECRET first}
         LLM_INDEXING_ENABLED: "true"
         OLLAMA_BASE_URL: http://host.docker.internal:11434
   ```

   設定可以解析，但容器能否連到本機 Ollama 待實測。GPU 要空著，否則會超過 30 秒逾時。開啟後，上架商品也會同步呼叫模型，步驟 1 可能變慢，所以先問一題暖機。

AI 範例資料寫著支援「貨到付款」，但系統沒有這個付款方式。避開「有哪些付款方式？」這題。

---

## 5. 現場風險與備案

| 風險 | 徵兆 | 備案 |
|---|---|---|
| 登入過期 | 突然被登出。token 效期只有 1 小時 | 開始前 10 分鐘全部重新登入，Swagger 也重新授權 |
| 視窗身分混淆 | 畫面帳號與看到的資料不一致 | 嚴格照 2.2 分視窗；重新整理頁面並重新登入 |
| 按付款出現「付款服務未啟用」 | 啟動時漏了 override | 用兩個 `-f` 重新執行 `up -d`，資料不會消失 |
| 訂單或庫存沒更新 | 切換視窗後看到舊資料 | 訂單：關閉再打開面板。商品：按「重新整理」。賣家表格：按「重新載入」 |
| 儀表板數字沒變 | 還在 15 秒快取內 | 等 15 秒再按「重新整理」，趁這時講索引的故事 |
| 推薦沒有出現 | 不到兩位買家同時買過，或在 30 秒快取內 | 確認 2.4 第 6 項；當場改講「熱銷商品」與「新上架」標籤 |
| 商品編號已存在 | 彩排用過 `S010` | 改用 `S011` |
| 優惠碼不能用 | 次數用完、未開始或已過期 | 管理員當場建一張，反而能示範後台 |
| 賣家看不到狀態按鈕 | 訂單混到 `P001` 到 `P003` | 改由管理員在「訂單管理」處理，順便說明多賣家規則 |
| 搶購時兩邊都失敗或都成功 | `S003` 庫存不是 1 | 賣家補貨調整後重做；仍不順就開 `OrderConcurrencyIntegrationTest` |
| 埠被占用 | 啟動時 8080 或 8081 報錯 | 設 `DEMO_PORT`、`DEMO_API_PORT` 改埠，網址跟著改 |
| 現場沒有網路 | 建置卡住 | 前一天建好映像，當天用 `up -d`，不加 `--build` |
| 整套起不來 | 服務一直不健康 | 播放事先錄好的完整流程，搭配架構圖與測試 |

**可能被追問的已知行為**，先準備好答案：

- 賣家可以對**未付款**的訂單出貨。這是保留的業務決策，見 [035](035-payment-integration.md)。
- 只要訂單裡有該商品就能評論，不檢查是否已付款、送達或取消（[ProductReviewRepository.java](../../backend/src/main/java/com/esun/shop/repository/ProductReviewRepository.java) 的 `hasPurchased`）。
- 修改密碼不會讓舊 token 失效，見 [074](074-phase4-3-member-admin.md) 的 Follow-up。

---

## 6. 開始前檢查清單

**前一天**

- [ ] 映像已建好，完整彩排過一次並記錄實際時間
- [ ] 錄好備用影片（完整流程；有 Ollama 時再錄客服）
- [ ] 決定 AI 客服用哪一個方案
- [ ] 若彩排過，已重置，或已換商品編號並替 `S003` 補貨

**開始前 30 分鐘**

- [ ] 終端機已設定 `DEMO_PAYMENT_CALLBACK_SECRET`，用兩個 `-f` 啟動
- [ ] 後端狀態 healthy，商城與 Swagger 都打得開
- [ ] 2.3、2.4 的帳號與資料齊全，`S010` 還沒建立，`S003` 庫存是 1
- [ ] 用買家二隨便建一張訂單，確認「前往付款」會出現沙盒面板，再取消該訂單

**開始前 10 分鐘**

- [ ] 四個視窗重新登入，帳號與 2.2 相符
- [ ] Swagger 已重新授權，`requestId` 已產生
- [ ] 買家購物車清空，收件地址已選好
- [ ] 記下儀表板目前的數字，現場只講變化量
- [ ] 確認 Tailscale Funnel 是關閉的
- [ ] 關掉通知、密碼管理員彈窗與無關分頁，瀏覽器放大到 125%
- [ ] 畫面上沒有 `.env`、後端日誌或密碼

---

## 7. 待實測

| # | 項目 | 為什麼還不能確定 |
|---|---|---|
| 1 | demo 堆疊加 override 能啟動，沙盒付款能走完 | 只解析過設定，沒有啟動 |
| 2 | 第一次建置需要多久 | 沒有建置 |
| 3 | 2.3 升級管理員的指令對真實容器有效 | 只用替代 shell 驗證引號與管線 |
| 4 | 搶購步驟的畫面訊息與順序 | 由前後端程式碼推得，沒有操作 |
| 5 | Swagger 送兩次的結果與庫存變化 | 有整合測試，但沒在 Swagger 操作 |
| 6 | 儀表板對照表的數字 | 由 SQL 與初始資料推算 |
| 7 | 沒有 Ollama 時，上架商品會不會變慢 | 程式會略過索引失敗；連線應立即被拒，但沒有量過 |
| 8 | 容器連到本機 Ollama | 沒有測試 `host.docker.internal` |
| 9 | 各步驟與總時間 | 估計值，需要彩排 |

---

## 8. 附註：手動測試手冊與程式碼不一致

[MANUAL_TESTING_GUIDE.md](../MANUAL_TESTING_GUIDE.md) 有多處落後，**demo 時不要照它操作**：

| 手冊 | 程式碼現況 |
|---|---|
| 6 種商品（iPhone 15 等） | 3 種，見 [02_data.sql](../../backend/DB/02_data.sql) |
| 註冊後要再登入 | 註冊後自動登入 |
| Token 24 小時 | 1 小時 |
| 按「加入購物車」、「確認下單」 | 商品卡片調整數量，按「建立訂單」；結帳前必須有收件地址 |
| 訂單狀態「已建立」 | 「待確認」 |
| 客服在上方頁籤 | 右下角「AI 客服」按鈕 |

修正手冊不在本任務範圍，列為後續工作。
