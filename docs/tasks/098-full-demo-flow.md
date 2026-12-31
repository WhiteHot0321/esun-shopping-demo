# 098 全專案 demo 流程

日期：2026-12-23（Asia/Taipei）。基線：`advanced-v2` @ `1e266f2`。風險 Low（只有文件，沒有改程式碼）。

這份文件由讀程式碼與文件寫成，**寫的時候沒有啟動任何服務**。畫面文字、狀態與計算規則都對照過原始碼；只能靠實際操作確認的部分標「待實測」，仍未測的列在第 7 節。之後照本文彩排過兩個版本，結果與耗時見 [104](104-demo-rehearsal-report.md)、[108](108-demo-remaining-tests-report.md) 與 [109](109-demo-nextday-ollama-report.md)；功能測試見 [099](099-full-demo-test-report.md) 與 [102](102-full-demo-retest-report.md)。

**一頁版**

1. 用 `docker-compose.demo.yml` 啟動（第 2.1 節）。預設就能用沙盒付款，不需要額外設定。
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

主動說明的限制：沒有部署到真實主機；ECPay 真實付款與回呼沒有驗證過，已決定不做（見 [project-state.md](../project-state.md)）。

### 兩個版本

| | 短版（約 5 分鐘） | 完整版（約 19 分鐘） |
|---|---|---|
| 步驟 | 0、1、2、3、6、8、10 的精簡版 | 0 到 10 全部 |
| 視窗 | 賣家、買家、管理員 | 再加買家二與一個 PowerShell 視窗 |
| 事前準備 | 與完整版相同（第 2 節），只是現場不必開 W4 與 PowerShell | 第 2 節全部 |

**短版省略**：搶購最後一件（步驟 4）、重送訂單（步驟 5）、評論與推薦（步驟 7）、AI 客服（步驟 9）。前兩項是最有力的工程證據，所以短版收尾要口頭帶過，並指出有自動測試。

短版時間分配：開場 30 秒 → 上架 40 秒 → 用券下單 60 秒 → 付款失敗再成功 40 秒 → 出貨 30 秒 → 儀表板與停用帳號 60 秒 → 稽核 25 秒 → 收尾 15 秒。

以上是含講解的預算，**沒有實測過**。已實測的只有自動化操作：完整版步驟 1 到 9 連續走完 48 到 54 秒（加選做退款 56 到 59 秒），短版 31 到 34 秒。照本文講稿的字數**估算**，含講解約為完整版 6 到 13 分鐘、短版 3.5 到 8.5 分鐘；短版若把「工程重點」全部講完，可能超過 5 分鐘。實際長度要由講者自己計時（[108](108-demo-remaining-tests-report.md#含講解的時間估算)）。

---

## 2. 事前準備

### 2.1 啟動哪個堆疊

用 `docker-compose.demo.yml`（MySQL + 後端 + 前端，不用 `.env`）。

它預設使用沙盒付款（`PAYMENT_PROVIDER: sandbox`），不需要 override 檔或自己產生金鑰（[100](100-demo-blocking-p2-fixes.md)）。

**每個指令都要帶 `-p esun-demo-show`。** 不帶的話，專案名是預設的 `esun-shopping-demo`：啟動會接上那個名稱底下的舊資料，儀表板數字對不上；重置則會**永久刪除**舊資料。

在 repo 根目錄啟動。**前一天**先跑一次，讓映像建好；demo 當天要照 2.5 重置後再啟動一次，原因見該節：

```powershell
docker compose -p esun-demo-show -f docker-compose.demo.yml up -d --build
```

確認三個服務都在執行，且 mysql、backend 顯示 healthy：

```powershell
docker compose -p esun-demo-show -f docker-compose.demo.yml ps
```

全新的資料庫已實測能啟動並走完沙盒付款（[102](102-full-demo-retest-report.md)）。有建置快取時約 46 秒（[104](104-demo-rehearsal-report.md)）。沒有任何快取時，只建置就要約 3 分 7 秒（含下載基底映像與依賴、編譯 Caddy），加上啟動約 33 秒，合計約 3 分 40 秒；下載 MySQL 映像的時間另計，網路慢會更久（[108](108-demo-remaining-tests-report.md)）。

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
   "UPDATE member SET role='ADMIN', token_version=token_version+1 WHERE email='demo-admin@example.com'; SELECT ROW_COUNT();" | docker compose -p esun-demo-show -f docker-compose.demo.yml exec -T mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD exec mysql -uroot esun_shop'
   ```

   應該顯示 `1`。已對真實容器實測（[104](104-demo-rehearsal-report.md)）。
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
| 5 | W2、W4、買家三 | 各新增一筆收件地址，**勾選「設為預設地址」**，全部用假資料。一個一個做，不要同時按儲存（多人同時儲存可能有人失敗，見 [109](109-demo-nextday-ollama-report.md)） | 結帳必填；步驟 5 靠預設地址 |
| 6 | W4 與買家三 | 各下一張訂單：`S001` × 1 加 `S002` × 1，並用沙盒付款成功 | 推薦需要至少 2 位不同買家 |
| 7 | PowerShell | 執行下面的「步驟 5 準備」 | 重送訂單示範 |

`S010` 旅行保溫瓶（890，庫存 10）**留到現場上架**，不要先建。

**步驟 5 準備**（不要投影）。開一個新的 PowerShell 視窗貼上，在跳出的視窗輸入 W2 買家的密碼。密碼與 token 只留在這個視窗的變數裡，不會印出來：

```powershell
$cred = Get-Credential demo-buyer@example.com
$api = 'http://localhost:8081/api'
$login = @{ email = $cred.UserName; password = $cred.GetNetworkCredential().Password } | ConvertTo-Json
$auth = @{ Authorization = 'Bearer ' + (Invoke-RestMethod "$api/auth/login" -Method Post -ContentType 'application/json' -Body $login).data.token }
$order = @{ requestId = [guid]::NewGuid().ToString(); items = @(@{ productId = 'S002'; quantity = 1 }) } | ConvertTo-Json
Remove-Variable cred, login
Clear-Host
```

token 效期 1 小時，過期就重貼一次。投影時不要輸入 `$auth`，它會印出 token。

**不要在投影時用 Swagger 登入、授權或按 Execute**：實測按 Execute 後，畫面的 curl 指令會顯示完整 token；用它呼叫登入，還會顯示密碼（[104](104-demo-rehearsal-report.md)）。要介紹 API 時，只瀏覽 Swagger 的清單就好。

商品名稱可以使用 `'`、`"`、`<`、`>`，畫面會照原樣顯示（[101](101-demo-p2-auth-review-fixes.md)）。

### 2.5 重置

**demo 當天做，不要前一天做。** 儀表板的「今日」只算當天建立的訂單，前一天建好的初始訂單與準備訂單隔天都不算，數字會對不上步驟 8 的表。

清空資料庫與上傳的圖片，**無法復原**：

```powershell
docker compose -p esun-demo-show -f docker-compose.demo.yml down -v
```

然後重做 2.1 的啟動與 2.3、2.4。執行前確認指令裡有 `-p esun-demo-show`。連接埠 8080／8081 同時只能給一份堆疊使用，若被占用，先停掉另一份。

不想重置時（例如前一天已彩排過），沿用現有的帳號與準備資料，**不要重做 2.4 的第 1 到 6 項**（「步驟 5 準備」仍要重做），四個視窗重新登入，並注意四件事：

1. **換商品編號**：本文所有 `S010` 都換成沒用過的編號，例如 `S011`（上架、下單、評論）。已下架的編號也不能重複使用。
2. **`S003` 的庫存要剛好是 1**（只有完整版需要）：先看現在的庫存，**是 0 才補 1 件**，已經是 1 就不要補。上次做過選做退款的話，它已經回到 1；多補一件，步驟 4 兩個人都會買到。補貨由 W1 賣家在「我的商品管理」操作。
3. **只講增加量**：`S002` 庫存、待付款與待退款會延續上次的結果；「今日」的數字只算當天建立的訂單，所以當天彩排過就會包含彩排的訂單，前一天的則不算。開始前先記下 `S002` 庫存與儀表板數字，再對照步驟 8 的「現場增加」表。
4. **`DEMO10` 每人只能用 3 次**，兩個版本每走一次，W2 買家都會用掉 1 次。第 4 次會顯示「您已達此優惠券的使用次數上限」。W2 已用過 3 次的話，先由 W3 照 2.4 第 4 項的條件建一張 `DEMO11`，步驟 2 改輸入 `demo11`。

真的跨過午夜再走完整版已實測，數字與步驟 8 的「現場增加」表相同（[109](109-demo-nextday-ollama-report.md)）；同一天再走一次也已實測，短版的隔天只有模擬過（[108](108-demo-remaining-tests-report.md)）。「今日」以台北時間 00:00 為界。

---

## 3. 流程（一個故事）

> 一位賣家上架新商品，一位買家用優惠券買下它。付款先失敗、再成功。賣家出貨，買家留下評論。最後管理員檢查今天的營運，處理一個有問題的帳號。

標「短」的步驟短版也要做。畫面**不會自動更新**，每次切換視窗都要照指示重新整理。

### 步驟 0：開場（1.5 分鐘，短版 30 秒）

- **誰／操作**：講者。開 README 的架構圖（[architecture.svg](../architecture.svg)）與商城首頁。
- **觀眾看到**：三層架構與商品列表。
- **說**：「功能你們都看過，今天看的是同時搶購、重複送出、付款失敗時，資料還對不對。」
- **注意**：架構圖有兩處過時，不要照著唸。圖上寫「Spring Boot 3.x」，實際是 4.1；「後端 112 · 前端 28 組測試」是舊數字，現在多很多。圖中的 Redis 與 Ollama 不在 demo 堆疊裡。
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
  - 「會員編號」欄位是唯讀的，結帳請求也不會送出它，後端只認 JWT。依據：[CartController.java](../../backend/src/main/java/com/esun/shop/controller/CartController.java)。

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

- **誰／操作**：切到已完成「步驟 5 準備」的 PowerShell 視窗。先輸入 `$order` 讓觀眾看到內容，再貼上：

  ```powershell
  1..2 | ForEach-Object {
    $r = Invoke-WebRequest "$api/orders" -Method Post -Headers $auth -ContentType 'application/json' -Body $order -UseBasicParsing
    "第 $_ 次：HTTP $($r.StatusCode)，orderId = $(($r.Content | ConvertFrom-Json).data.orderId)"
  }
  ```

- **觀眾看到**：兩次都是 200，`orderId` 相同。回商城重新整理，`S002` 庫存只少 1（重置後是 28 → 27；不重置時是開始前記下的數字 − 1）。
- **說**：「網路逾時後重送很正常。同一次結帳用同一個識別碼，伺服器就認得它已經處理過。」
- **工程重點**：
  - `requestId` 是資料表主鍵，和訂單在同一個交易寫入；交易失敗時識別碼也一起取消，可以重試。
  - 識別碼相同但內容不同，會回 409，不會誤認成重試（[107](107-order-request-content-check.md)）。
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
  3. 切到 W4，打開「我的訂單」。**如果面板原本就開著，先關閉再打開**：同一個按鈕按下去只會把它關起來，不會送出請求，也就不會被登出。
  4. 回 W3 重新啟用該帳號，再開「稽核日誌」。
- **短版差異**：沒有 W4，第 2 點改為停用 `demo-buyer@example.com`，第 3 點改用 W2。W2 的「我的訂單」在步驟 6 已經打開，所以一定要先關閉再打開。
- **觀眾看到**：
  - 儀表板有今日訂單、營收、付款失敗 1 筆、低庫存 `S003`（完整版剩 0，做過選做退款則是 1；短版剩 1）與 `P001`（剩 5）；Redis 顯示「未啟用」。
  - W4（短版是 W2）立刻被登出，提示「登入已失效，請重新登入」；再登入會顯示「此帳號已停用，請聯絡管理員」。
  - 稽核列出誰、何時、改了什麼，以及變更前後的值。
- **說**：「JWT 原本發出去就收不回來。這裡每個請求都核對版本號，所以停用立刻生效，不必等 token 過期。」
- **工程重點**：
  - 停用或改角色會增加 `token_version`。不能停用自己，也不能移除最後一位管理員。依據：[JwtAuthFilter.java](../../backend/src/main/java/com/esun/shop/security/JwtAuthFilter.java)、[074](074-phase4-3-member-admin.md)、`MemberAdminIntegrationTest`。
  - 儀表板快取 15 秒。加索引時發現付款更新會因此死鎖，已修正並加上回歸測試。依據：[095](095-phase4-5-ops-dashboard.md)、[096](096-ops-dashboard-indexes.md)。
  - 稽核涵蓋商品、訂單狀態、評論審核、優惠券與會員。**付款和登入不在稽核範圍內**，付款紀錄在 `payment` 資料表。

儀表板數字對照（兩個版本都已實測，[104](104-demo-rehearsal-report.md)）。條件是資料庫在 demo 當天建立、2.4 已完成，並照該版本做完步驟 6 以前的步驟：

| 指標 | 準備完成後 | 完整版 | 短版 |
|---|---|---|---|
| 今日訂單數 | 5 | 8 | 6 |
| 今日營收 | NT$103,700 | NT$105,590 | NT$105,590 |
| 待付款訂單 | 1 | 3 | 1 |
| 今日付款失敗 | 0 | 1 | 1 |
| `S003` 庫存 | 1 | 0（做過選做退款則是 1） | 1 |

短版少了步驟 4、5 的兩張未付款訂單，所以訂單數與待付款各少 2，營收相同。檢查清單那張先建立再取消的訂單不影響這些數字。

初始的 3 筆舊訂單會用「建立資料庫的時間」當成訂單時間，所以重置與 2.4 都要在 demo 當天做，並避免跨過午夜。

如果沒有在當天重置，就不要對照上表，改講**現場增加了多少**（已實測，[108](108-demo-remaining-tests-report.md)、[109](109-demo-nextday-ollama-report.md)）：

| 指標 | 完整版增加 | 短版增加 |
|---|---|---|
| 今日訂單數 | 3 | 1 |
| 今日營收 | NT$1,890 | NT$1,890 |
| 待付款訂單 | 2 | 0 |
| 今日付款失敗 | 1 | 1 |

### 步驟 9：AI 客服（1.5 分鐘）

- **誰／操作**：W2 買家。右下角「AI 客服」，點「怎麼申請退換貨？」。
- **觀眾看到**：demo 堆疊沒有模型，所以顯示「AI 客服服務暫時無法使用，請稍後再試」與「重新詢問」。接著改看第 4 節的替代方案。採用方案 3 時，這裡會直接出現答案，下方列出 4 筆來源。
- **說**：「模型掛了只影響客服，商店照常運作。有模型時，它只能查登入者自己的訂單，而且只能讀。」
- **工程重點**：會員身分由伺服器綁定，模型就算傳別人的 Email 也會被忽略；查別人的訂單與查不存在的訂單，回覆相同。依據：[SupportService.java](../../backend/src/main/java/com/esun/shop/service/SupportService.java)、[090](090-rag-support-hybrid-and-order-tools.md)、`SupportOrderToolsIntegrationTest`。

### 步驟 10：收尾（短，1 分鐘）

- **操作**：開 GitHub Actions 的 [`advanced-v2` 執行結果](https://github.com/WhiteHot0321/esun-shopping-demo/actions?query=branch%3Aadvanced-v2)，再開 [README](../../README.md) 開頭的「目前狀態與限制」。[project-state.md](../project-state.md) 是很長的英文紀錄，有人想看細節再開。
- **注意**：清單裡可能有「已取消」的執行。連續合併時，還在排隊的執行會被更新的取代，不是測試失敗；只要最上面一筆是綠色即可。
- **說**：「剛才示範的後端規則都有自動測試，用真實的 MySQL 跑。沒做到的也寫在這裡：真實主機部署，以及 ECPay 的真實付款。」
- **工程重點**：Testcontainers 整合測試、映像漏洞掃描、例外必須有到期日。依據：[README](../../README.md)、[039](039-cicd-automation.md)、[097](097-caddy-xcaddy-build.md)。

### 選做：取消已付款的訂單（1 分鐘）

W4 把步驟 4 的 `S003` 訂單付款成功，再按「取消訂單」。確認視窗會提醒「退款需由人工處理，不會自動退回」（[106](106-demo-p3-small-fixes.md)）。儀表板的「待退款」增加 1，`S003` 庫存回到 1，W4 的商品列表會自動更新。因為這張訂單取消後不再計入，完整版的今日訂單由 8 變 7、待付款由 3 變 2，營收不變；用「現場增加」表時，今日訂單改為增加 2、待付款改為增加 1。說明：系統只**標記**待退款，不會自動退款。要做的話放在步驟 8 之前（步驟 8 會停用這個帳號），步驟 8 的數字也會跟著改變。做完後 W4 的「我的訂單」還開著，**先把它關閉**再進步驟 8。

---

## 4. Demo 堆疊做不到的事

| 做不到 | 原因 | 替代方案 |
|---|---|---|
| **真實 ECPay 付款** | 需要公開網址接收回呼，而 Tailscale Funnel 已關閉且要維持關閉；付款也必須由本人操作 | 沙盒示範同一套入帳邏輯，再開 `EcpayPaymentIntegrationTest` 與 [035](035-payment-integration.md) 的紀錄：送出的表單曾被 ECPay 測試站接受，真實回呼尚未收過。[072](072-phase33-22-ecpay-stage-runbook.md) 需要 Funnel，已於 2026-12-29 決定不做 |
| **AI 客服** | 沒有 Ollama，且關閉索引 | 見下方三個方案 |
| **Redis 預扣庫存與降級** | 沒有 Redis，開關預設也是關閉 | 儀表板顯示「未啟用」，說明庫存仍由資料庫保證；證據用 [013 演練紀錄](013-phase25-outage-drill-result-zh.md) 與 `RedisLiveOutageIntegrationTest` |
| **監控、HTTPS、Flyway** | 只在正式環境的 compose | 開 [架構圖](../architecture.svg) 與 [事故手冊](../runbook-incident.md) 說明 |
| **寄出重設密碼信** | 沒有寄信服務，重設權杖只寫在後端日誌 | 不示範，也不要在投影時打開那段日誌 |

**AI 客服的三個方案**，依穩定度排序：

1. **看降級，再看紀錄**：照步驟 9 顯示錯誤訊息，然後開 [090](090-rag-support-hybrid-and-order-tools.md) 的實測表。最穩，建議當預設。
2. **事先錄影**：在方案 3 可用時錄一段登入後詢問訂單的過程。
3. **接本機 Ollama**：需要已下載 `qwen3:8b` 與 `bge-m3`。在 repo 外建立一個 override 檔：

   ```powershell
   @'
   services:
     backend:
       environment:
         LLM_INDEXING_ENABLED: "true"
         OLLAMA_BASE_URL: http://host.docker.internal:11434
   '@ | Out-File -Encoding ascii "$HOME\esun-demo.override.yml"
   ```

   再用兩個檔案啟動：

   ```powershell
   docker compose -p esun-demo-show -f docker-compose.demo.yml -f "$HOME\esun-demo.override.yml" up -d --build
   ```

   照上面的寫法已實測可行（[109](109-demo-nextday-ollama-report.md)），數字如下（RTX 3060 Ti 8 GB）：

   | 情況 | 實測 |
   |---|---|
   | 第一次啟動建立索引 | 4 到 6 秒（[102](102-full-demo-retest-report.md) 量到約 13 秒）。完成前客服會回覆暫時無法使用 |
   | 第一題（模型還沒載入） | 7.7 秒 |
   | 暖機後 | 一般問題 0.3 到 2 秒，訂單問題 1.1 到 4.5 秒 |
   | GPU 被別的程式占用 | 第一題 24.9 秒，後面有一題超過 30 秒逾時，顯示「暫時無法使用」 |
   | 步驟 1 上架商品 | 模型已載入 0.1 到 0.9 秒，沒載入約 2.4 秒，不接 Ollama 約 0.13 秒 |

   展示時注意四件事：

   - **先看 GPU**：執行 `nvidia-smi` 與 `ollama ps`，關掉遊戲、影片分析與其他模型。8 GB 顯示記憶體放不下兩個大模型，別的程式載入模型時，客服的模型會被擠掉。
   - **進步驟 9 之前再暖機一次**：模型閒置 5 分鐘就會自動卸載，下一題又要 5 到 8 秒。開場前暖機，到步驟 9 已經失效。可以在步驟 8 開始前，用 W1 先問一題。
   - **可以現場問庫存**：客服回答前會讀資料庫目前的價格與庫存，下單、取消後馬上反映，賣完的 `S003` 會是 0 件（[110](110-support-live-stock.md) 修正；之前的版本會回答舊庫存）。已下架的商品不會再出現在答案裡。
   - 可以現場示範：問步驟 1 剛上架商品的價格（馬上查得到）、「我最近的訂單狀態？」，以及用 W2 查買家二的訂單編號（回答找不到此訂單）。

系統只支援信用卡線上付款，AI 範例資料已改為「暫不支援貨到付款」（[101](101-demo-p2-auth-review-fixes.md)）。

---

## 5. 現場風險與備案

| 風險 | 徵兆 | 備案 |
|---|---|---|
| 登入過期 | 突然被登出。token 效期只有 1 小時 | 開始前 10 分鐘全部重新登入，並重做「步驟 5 準備」 |
| 視窗身分混淆 | 畫面帳號與看到的資料不一致 | 嚴格照 2.2 分視窗；重新整理頁面並重新登入 |
| 按付款出現「目前未開放線上付款」 | 啟動了別的 compose 檔 | 用 2.1 的指令重新執行 `up -d` |
| 訂單或庫存沒更新 | 切換視窗後看到舊資料 | 訂單：關閉再打開面板。商品：按「重新整理」。賣家表格：按「重新載入」 |
| 儀表板數字沒變 | 還在 15 秒快取內 | 等 15 秒再按「重新整理」，趁這時講索引的故事 |
| 推薦沒有出現 | 不到兩位買家同時買過，或在 30 秒快取內 | 確認 2.4 第 6 項；當場改講「熱銷商品」與「新上架」標籤 |
| 商品編號已存在 | 彩排用過 `S010` | 改用 `S011` |
| 優惠碼不能用 | 次數用完、未開始或已過期 | 管理員當場建一張，反而能示範後台 |
| 賣家看不到狀態按鈕 | 訂單混到 `P001` 到 `P003` | 改由管理員在「訂單管理」處理，順便說明多賣家規則 |
| 搶購時兩邊都失敗或都成功 | `S003` 庫存不是 1 | 賣家補貨調整後重做；仍不順就開 `OrderConcurrencyIntegrationTest` |
| 埠被占用 | 啟動時 8080 或 8081 報錯 | 設 `DEMO_PORT`、`DEMO_API_PORT` 改埠，網址跟著改 |
| 現場沒有網路 | 建置卡住 | 前一天建好映像，當天用 `up -d`，不加 `--build` |
| AI 客服很慢或逾時（方案 3） | 超過 10 秒沒有回答，或顯示暫時無法使用 | 通常是 GPU 被占用或模型剛被卸載。按「重新詢問」一次；還是不行就改用方案 1 |
| 整套起不來 | 服務一直不健康 | 播放事先錄好的完整流程，搭配架構圖與測試 |

**可能被追問的已知行為**，先準備好答案：

- 未付款的訂單可以「確認」，但不能「標記出貨」；畫面會寫「買家尚未付款，付款後才能出貨」。關閉付款功能（`PAYMENT_PROVIDER=none`）時不擋，否則所有訂單都會卡住（[105](105-unpaid-order-shipping.md)）。
- 評論需要該商品的訂單未取消，且已付款或已送達（[101](101-demo-p2-auth-review-fixes.md)）。
- 修改或重設密碼會讓舊 token 立刻失效；修改密碼的那個畫面會換到新 token，保持登入（[101](101-demo-p2-auth-review-fixes.md)）。

---

## 6. 開始前檢查清單

**前一天**

- [ ] 映像已建好，完整彩排過一次並記錄實際時間
- [ ] 錄好備用影片（完整流程；有 Ollama 時再錄客服）
- [ ] 決定 AI 客服用哪一個方案

**demo 當天，開始前 30 分鐘以前**

- [ ] 照 2.5 重置，用 2.1 的指令啟動（要展示 AI 客服時才加第二個 `-f`，並確認 GPU 空著），再重做 2.3、2.4
- [ ] 若選擇不重置：`S010` 已換成 `S011`、`S003` 庫存是 1（是 0 才補）、W2 的優惠券還有次數、已記下 `S002` 庫存與儀表板數字，現場只講增加量（見 2.5）

**開始前 30 分鐘**

- [ ] 後端狀態 healthy，商城打得開；當天重置的話，儀表板符合「準備完成後」那一欄
- [ ] 2.3、2.4 的帳號與資料齊全，`S010`（不重置時為 `S011`）還沒建立，`S003` 庫存是 1
- [ ] 用買家二隨便建一張訂單，確認「前往付款」會出現沙盒面板，再取消該訂單

**開始前 10 分鐘**

- [ ] 四個視窗重新登入，帳號與 2.2 相符
- [ ] （完整版）已重做「步驟 5 準備」，PowerShell 畫面是空的
- [ ] 買家購物車清空，收件地址已選好
- [ ] 記下儀表板目前的數字，現場只講變化量
- [ ] 確認 Tailscale Funnel 是關閉的
- [ ] 關掉通知、密碼管理員彈窗與無關分頁，瀏覽器放大到 125%
- [ ] 畫面上沒有 `.env`、後端日誌、密碼或 token，也沒有登入過的 Swagger 分頁

---

## 7. 仍未測

原本列出的項目，除了下面兩項，都已由 [102](102-full-demo-retest-report.md)、[104](104-demo-rehearsal-report.md)、[108](108-demo-remaining-tests-report.md) 與 [109](109-demo-nextday-ollama-report.md) 實測。這兩項需要本人操作，**使用者已於 2026-12-30 決定略過**，不算待辦：

| # | 項目 | 為什麼還不能確定 |
|---|---|---|
| 9 | 含講解的總時間 | 只有自動化操作的實測與文字量的估算，要由講者自己講一遍 |
| 新增 | 「步驟 5 準備」的 `Get-Credential` 密碼視窗 | 測試時用測試憑證代替，沒有真的在視窗輸入密碼；除了 `Clear-Host`，其餘指令都照原文執行過 |
