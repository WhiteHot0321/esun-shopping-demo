# 玉山購物車系統 — 手動測試使用說明書

**更新日期**：2026-12-24
**對照版本**：`advanced-v2` @ `1e266f2`

> 畫面文字、端點、資料表與指令都對照過原始碼，但更新這份文件時**沒有啟動服務**。只能靠實際操作確認的項目標「待實測」，集中列在[最後一節](#-待實測)。

---

## 📋 快速開始

本說明書涵蓋四種測試：
1. **前端 UI 測試** — 在瀏覽器中完整操作
2. **API 直接測試** — 使用 curl 驗證後端
3. **性能／壓力測試** — 使用 k6 腳本驗證並發與庫存一致性
4. **備份與恢復演練** — 用隔離暫存資料庫證明 MySQL dump 可完整還原

只想快速看畫面、不需要改程式時，改用 [README 的「快速體驗」](../README.md#快速體驗docker約-3-分鐘)（`docker-compose.demo.yml`，不用 `.env`）。本說明書用的是**開發堆疊** `docker-compose.yml`，兩者的網址與容器不同。

### 環境需求

| 工具 | 版本 | 說明 |
|------|------|------|
| Docker Desktop | 最新 | 執行 MySQL、Redis、Ollama |
| Java（JDK） | 17 以上 | `backend/pom.xml` 的 `java.version` 是 17 |
| Maven | 3.9 | 要自行安裝，專案沒有附 Maven Wrapper；版本與 `backend/Dockerfile` 相同 |
| Node.js | 24.x，24.15 以上（或 22.x，22.22.2 以上） | CI 與前端映像使用 24；Node 20 已停止維護，`npm ci` 會出現 `EBADENGINE` 警告 |
| Git Bash | 隨 Git for Windows | 標示 `bash` 的指令在這裡執行 |
| k6、Python 3（可選） | — | 只有第七步需要 |

標示 `powershell` 的指令在 PowerShell 執行。沒有特別說明時，指令都從專案根目錄執行。

### 預設連接埠

| 服務 | 預設連接埠 | 改埠的環境變數 |
|------|-----------|-----|
| 前端（Vite dev server） | 5173 | 無（寫在 `frontend/vite.config.js`） |
| 後端 API | 8080 | `SERVER_PORT` |
| MySQL | 3306 | `DB_PORT` |
| Redis | 6379 | `REDIS_PORT` |
| Ollama | 11434 | `OLLAMA_PORT`（要一起改 `OLLAMA_BASE_URL`） |

---

## 🚀 第一步：環境設定

### 1.1 設定環境變數

在專案根目錄複製範本：

```bash
cp .env.example .env
```

打開 `.env`，填入兩個必填的值。它們**沒有預設值**，留空就無法啟動：

| 變數 | 要求 |
|---|---|
| `DB_PASSWORD` | 自訂的本機 MySQL root 密碼 |
| `JWT_SECRET` | 至少 32 bytes 的隨機字串 |

產生隨機值（Git Bash）：

```bash
openssl rand -base64 48
```

或用 PowerShell：

```powershell
$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

**說明**：
- `.env` 已列入 `.gitignore`，不要提交，也不要把裡面的值貼到文件或 issue。
- 值裡面不要用 `$`、`#`、引號或空白：Docker Compose 與第三步的匯出指令解析方式不同，兩邊讀到的值可能不一樣。
- 後端在本機執行，所以 `DB_HOST` 保持 `localhost`、`OLLAMA_BASE_URL` 保持 `http://localhost:11434`。
- `DB_NAME` 保持 `esun_shop`：初始化 SQL 直接寫死 `USE esun_shop`。
- 要測付款（場景 7），另外加上 `PAYMENT_PROVIDER=sandbox`，並把 `PAYMENT_CALLBACK_SECRET` 設為至少 16 字元的隨機值。預設是 `none`，不能付款。
- `LLM_PROVIDER` 只支援 `ollama`（預設）與 `claude`（尚未實作，回 501）。**不要設成 `none`**：沒有對應的實作，後端會無法啟動（待實測）。不用客服時保留 `ollama`，再加 `LLM_INDEXING_ENABLED=false` 即可。

### 1.2 檢查 Docker 環境

```bash
docker --version
docker compose version
```

---

## 🐳 第二步：啟動 Docker Compose

### 2.1 啟動 MySQL、Redis、Ollama

```bash
docker compose up -d
```

`docker-compose.yml` 只有這三個服務，**不含後端與前端**（見第三、四步）：

| 服務 | 容器名稱 | 用途 |
|---|---|---|
| `mysql` | `esun-mysql` | 資料庫。只有在資料 volume 是空的時候才執行初始化 |
| `redis` | `esun-redis` | 庫存預扣。預設關閉（`STOCK_REDIS_ENABLED=false`），不啟動也能下單 |
| `ollama` | `esun-ollama` | AI 客服。**不會自動下載模型**，見場景 8 |

只需要資料庫時，用 `docker compose up -d mysql`。

首次啟動時，MySQL 會依檔名順序執行 `backend/DB/` 的所有 SQL：

```
01_schema.sql                 08_shopping_cart.sql          15_recommendation.sql
02_data.sql                   09_product_review.sql         16_member_admin.sql
03_stored_procedures.sql      10_product_management.sql     17_rag_policy_source.sql
04_add_order_request.sql      11_order_status.sql           18_ops_dashboard_indexes.sql
04_faq.sql                    12_audit_log.sql              19_demo_p2_data_fixes.sql
04_member.sql                 13_payment.sql                20_audit_log_append_only.sql
05_password_reset_token.sql   14_coupon.sql
06_member_profile.sql
07_shipping_address.sql
```

### 2.2 驗證容器狀態

```bash
docker compose ps
```

三個服務的狀態都應是 `Up`。只有 `redis` 會顯示 `(healthy)`，因為另外兩個沒有設定 healthcheck。

### 2.3 檢查 MySQL 初始化

這個指令在 PowerShell 與 Git Bash 都能用。密碼不用打：Compose 會把 `.env` 的 `DB_PASSWORD` 傳進容器，成為 `MYSQL_ROOT_PASSWORD`，指令直接在容器內讀取。

```bash
echo "SHOW TABLES;" | docker compose exec -T mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD exec mysql -uroot esun_shop'
```

應列出 17 張表：

```
Tables_in_esun_shop
audit_log
coupon
coupon_member_usage
doc_embedding
faq
member
order_detail
order_request
order_status_history
password_reset_token
payment
product
product_image
product_review
shipping_address
shop_order
shopping_cart
```

初始化需要一點時間，剛啟動就查可能連不上或表還沒建完，等幾秒再試。若一直缺表，見[疑難排解問題 1](#問題-1mysql-無法連接或缺少資料表)。

---

## 🔧 第三步：啟動後端

> ⚠️ **Spring Boot 不會自動讀取 `.env`。** 每開一個新的終端機，都要先匯出環境變數，否則後端會因為缺少 `DB_PASSWORD`、`JWT_SECRET` 而無法啟動。

### 3.1 方式一：Maven（推薦；開發用）

PowerShell，在專案根目錄依序執行。先匯出 `.env`：

```powershell
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s][^=]*=' } | ForEach-Object { $k,$v = $_ -split '=',2; Set-Item "env:$($k.Trim())" $v.Trim() }
```

再啟動：

```powershell
mvn -f backend/pom.xml spring-boot:run
```

或用 Git Bash：

```bash
set -a; source <(tr -d '\r' < .env); set +a
mvn -f backend/pom.xml spring-boot:run
```

日誌出現 `Started EsunShoppingApplication in … seconds` 就是啟動完成。

### 3.2 方式二：打包後執行

同樣要先匯出 `.env`：

```bash
cd backend
mvn -DskipTests clean package
java -jar target/shopping-backend-1.0.0.jar
```

不加 `-DskipTests` 會一併執行測試，整合測試需要 Docker。

上傳的商品圖片存在**執行目錄**下的 `uploads/products`（可用 `PRODUCT_IMAGE_DIRECTORY` 改）。請固定在 `backend/` 執行 jar，換目錄會找不到先前上傳的圖片。

### 3.3 驗證後端啟動

在**另一個終端**（Git Bash）執行：

```bash
curl -s http://localhost:8080/api/products/available
```

期望回應（以下節錄第一項並排版過，實際欄位順序可能不同）：

```json
{
  "success": true,
  "message": "success",
  "code": null,
  "data": [
    {
      "productId": "P001",
      "productName": "osii 舒壓按摩椅",
      "price": 98000.00,
      "quantity": 5,
      "creatorId": null,
      "deletedAt": null,
      "averageRating": 0.00,
      "reviewCount": 0,
      "imageUrls": []
    }
  ]
}
```

也可以開 Swagger UI 看完整的 API 清單：http://localhost:8080/swagger-ui.html

---

## 💻 第四步：啟動前端

### 4.1 開發伺服器

```bash
cd frontend
npm install      # 首次執行；之後可省略
npm run dev
```

打開 http://localhost:5173，應看到左上角的「ESUN Shop」、「商品列表」與右側的登入表單、購物車。

請用 `localhost`，不要用 `127.0.0.1`：後端預設只允許來自 `http://localhost:5173` 的請求（`CORS_ALLOWED_ORIGINS`）。

後端不在 8080 時，在 `frontend/.env` 設定 `VITE_API_BASE_URL`（預設 `http://localhost:8080/api`）後重啟前端。

### 4.2 測試與打包

```bash
npm test          # checkout 單元測試（node --test）與元件測試（Vitest）
npm run build     # 編譯成靜態資源
npm run preview   # 預覽編譯結果
```

`npm run preview` 的埠和開發伺服器不同。要在預覽頁呼叫後端，得先把預覽網址加進 `CORS_ALLOWED_ORIGINS`（多個網址用逗號分隔）並重啟後端。

---

## 🧪 第五步：前端 UI 測試場景

以下庫存數字假設資料庫剛初始化，且依序執行場景 1 到 7。畫面不會自動更新別人造成的變動，要看最新庫存請按「重新整理」。

### 場景 1：查詢商品列表 ✅

**操作步驟**：開啟 http://localhost:5173 ，不需要登入。

**預期結果**：「商品列表」下方顯示「共 3 項商品有庫存」，卡片如下：

| 編號 | 商品 | 價格 | 庫存標籤 |
|---|---|---|---|
| P001 | osii 舒壓按摩椅 | NT$98,000 | 僅剩 5 件 |
| P002 | 網友最愛起司蛋糕 | NT$1,200 | 庫存 50 |
| P003 | 真愛密碼項鍊 | NT$8,500 | 庫存 20 |

- 庫存 5 件以下顯示「僅剩 N 件」，其餘顯示「庫存 N」；庫存為 0 的商品不會出現。
- 每張卡片有評分（`★ 0.0（0 則）`）、「查看評論」按鈕，以及 −／＋ 數量調整。
- 在「搜尋商品名稱或編號」輸入 `P002`，只剩起司蛋糕；輸入不存在的字會顯示「找不到符合「…」的商品」。

---

### 場景 2：註冊、登出與登入 🔐

**註冊**：
1. 在右側表單點「註冊」頁籤（標題變成「建立新帳號」）
2. 輸入 Email `test.user@example.com` 與至少 8 碼的密碼（沒有「確認密碼」欄位）
3. 點「註冊並登入」

**預期結果**：
- 提示「註冊成功，已自動登入」，**不需要再登入一次**
- 上方顯示 Email 與「我的訂單」、「個人資料」、「修改密碼」、「登出」
- 開發者工具（F12）→ Application → Local storage 有 `accessToken`、`authenticatedEmail`、`authenticatedRole`（值為 `BUYER`）

**登出再登入**：
1. 點「登出」，提示「已登出」
2. 在「登入」頁籤輸入同一組帳密，點「登入」

**預期結果**：提示「歡迎回來，test.user@example.com」。

**邊界案例**：

| 操作 | 預期 |
|---|---|
| 密碼錯誤，或帳號不存在 | 都顯示「帳號或密碼錯誤」（刻意不區分），密碼欄清空 |
| 註冊時密碼少於 8 碼 | 欄位下方顯示「密碼長度至少需 8 碼」，不送出 |
| 用已註冊的 Email 再註冊 | 「此 Email 已被註冊」 |
| 後端沒開或網路中斷 | 「無法連線到伺服器，請確認網路後再試一次」 |

「忘記密碼？」不會真的寄信：系統沒有寄信服務，重設 token 只寫在後端日誌。

---

### 場景 3：建立單商品訂單 🛒

**前提條件**：已登入。訪客時選的商品不會帶進會員購物車，所以請**先登入再選商品**。

**操作步驟**：
1. 在 P002 卡片按「＋」，數量變成 1；右側購物車出現該商品，總金額 NT$1,200（沒有「加入購物車」按鈕，調整數量就是加入）
2. 購物車的「收件地址」下方點「新增收件地址」，填寫標籤、收件人、電話、地址（郵遞區號可留空），點「儲存地址」。請用假資料
3. 點「建立訂單」

**預期結果**：
- 還沒有收件地址時，「建立訂單」不能按，下方顯示「請先選擇或新增收件地址」
- 第一筆地址會自動成為預設地址，選單中以 `★` 標示
- 成功後提示「訂單建立成功，訂單編號：Ms…，請至「我的訂單」完成付款」，購物車清空
- 訂單編號是 `Ms` + 17 位時間戳 + 6 碼英數
- P002 庫存從 50 變成 49

**查看訂單**：點上方「我的訂單」，新訂單顯示：
- 狀態「待確認」、付款狀態「未付款」、金額 NT$1,200
- 商品「網友最愛起司蛋糕 × 1（NT$1,200）」、收件資料、狀態時間軸
- 「取消訂單」與「前往付款」按鈕

「會員編號」欄位是唯讀的；訂單一律屬於登入的帳號。

---

### 場景 4：建立多商品訂單 🛍️

**操作步驟**：
1. 調整數量：P001 × 1、P002 × 2、P003 × 3
2. 核對購物車小計：
   - P001：98,000 × 1 = 98,000
   - P002：1,200 × 2 = 2,400
   - P003：8,500 × 3 = 25,500
   - **總金額：NT$125,900**
3. 選好收件地址，點「建立訂單」

**預期結果**：訂單建立成功；庫存變成 P001 = 4、P002 = 47、P003 = 17。

---

### 場景 5：庫存不足 ❌

**A. 畫面會先擋下**
1. 在 P003 的數量欄直接輸入 `99` 後按 Tab
2. 數量變成 17，並提示「「真愛密碼項鍊」庫存只剩 17 件，已調整數量」
3. 點購物車的「清空」

**B. 畫面過期時，由後端擋下（HTTP 409）**
1. 開一個無痕視窗，註冊第二個帳號並新增收件地址。同一個瀏覽器的一般分頁會共用登入身分，不能用來模擬兩個人
2. 兩個視窗都把 P001 調成 4 件
3. 視窗甲點「建立訂單」，成功
4. 視窗乙**不要重新整理**，直接點「建立訂單」

**預期結果**：
- 視窗乙顯示「商品庫存不足: P001」，沒有建立訂單
- 接著提示「庫存已變動，購物車中的 P001 已自動調整」，P001 從商品列表與購物車消失（已售完）

做完後，在視窗甲的「我的訂單」取消這張訂單，讓 P001 回到 4 件。

---

### 場景 6：重複送出（冪等性）📋

**說明**：每次結帳都帶一個 `requestId`。結果不明時用同一個 `requestId` 重送，後端會回傳原訂單，不會重複扣庫存。

**A. 連續點擊**：送出期間按鈕會停用並顯示「訂單送出中…」，快速連點只會建立一張訂單。

**B. 結果不明後重試**（待實測）：
1. 把 P002 調成 1 件，選好地址，**等數量同步完成**（Network 沒有進行中的請求）
2. F12 → Network → 改為 Offline
3. 點「建立訂單」。購物車上方出現「上一筆訂單結果尚未確認」
4. 把 Network 改回 No throttling，點「重試未確認訂單」

**預期結果**：提示訂單建立成功，「我的訂單」只多一張，P002 只少 1 件。

步驟 B 的第一次請求沒有送達後端。要驗證「已成立的訂單再送一次」，請用 [6.5 的 API 測試](#65-重送同一筆訂單冪等性)。

---

### 場景 7：取消與付款 💳

**取消訂單**：
1. 在「我的訂單」對「待確認」的訂單點「取消訂單」，並在確認視窗按「確定」
2. 提示「訂單已更新為「已取消」」，狀態變「已取消」，庫存退回

「待確認」與「已確認」可以取消，出貨後就不行。取消後，同一個畫面的商品列表會自動更新庫存。取消已付款的訂單時，確認視窗會提醒退款要人工處理。

**未付款不能出貨**（啟用付款時）：賣家確認未付款的訂單後，不會出現「標記出貨」，而是顯示「買家尚未付款，付款後才能出貨」。買家付款後重新打開「訂單管理」就會出現。`PAYMENT_PROVIDER=none` 時不擋。

**付款**：
- 預設（`PAYMENT_PROVIDER=none`）：點「前往付款」會顯示「付款服務未啟用（開發環境請設定 PAYMENT_PROVIDER=sandbox）」，回 503。這是預期行為。
- 沙盒（依 1.1 設定，重新匯出 `.env` 並重啟後端）：
  1. 點「前往付款」，出現「沙盒付款（僅供開發/展示）」
  2. 點「模擬付款失敗」→ 標記變「付款失敗」，按鈕變「重新付款」
  3. 點「重新付款」→「模擬付款成功」→ 標記變「已付款」

沙盒不會真的扣款，只能用在開發與展示。

---

### 場景 8：AI 客服 🤖

**前提條件**：Ollama 正在執行，且已下載兩個模型（合計約 6.4 GB）：

```bash
docker exec esun-ollama ollama pull qwen3:8b
docker exec esun-ollama ollama pull bge-m3
curl -s http://localhost:11434/api/tags
```

最後一個指令的輸出要包含 `qwen3:8b` 與 `bge-m3`。若本機另外裝了 Ollama，它可能已經占用 11434，請看 `.env.example` 的說明。

後端**啟動時**才會建立搜尋索引，所以模型下載完要重啟後端。

**操作步驟**：
1. 點右下角的「AI 客服」（不用登入）
2. 點範例問題「怎麼申請退換貨？」，或自己輸入後點「送出」

**預期結果**：
- 顯示中文回答，下方列出參考來源，標籤為「商品」、「FAQ」或「政策」加上標題。來源不顯示相似度，也不能點擊
- 登入後會多一個範例「我最近的訂單狀態？」，只能查到自己的訂單；未登入時會請你先登入
- AI 回答的文字每次可能不同，請核對內容是否符合來源，不要逐字比對
- 第一題要載入模型，會比較慢

**邊界案例**：

| 操作 | 預期 |
|---|---|
| 空白問題 | 「送出」不能按 |
| 超過 500 字 | 輸入框最多只能輸入 500 字；直接呼叫 API 會回 400 |
| Ollama 沒開、逾時（預設 30 秒）或缺模型 | 「AI 客服服務暫時無法使用，請稍後再試」（503），並出現「重新詢問」 |

> 系統只支援信用卡線上付款。問「可以貨到付款嗎？」，客服應回答不支援。

---

### 其他功能

這份說明書沒有逐步涵蓋下列功能，規格與驗證方式見各任務紀錄：

| 功能 | 需要的角色 | 參考 |
|---|---|---|
| 商品評論 | 買過該商品的會員（訂單未取消，且已付款或已送達） | [028](tasks/028-product-reviews-system.md) |
| 我的商品管理 | 賣家、管理員 | [031](tasks/031-seller-product-management.md) |
| 訂單管理（確認、出貨、送達） | 賣家、管理員 | [033](tasks/033-order-status-flow.md) |
| 稽核日誌 | 管理員 | [034](tasks/034-audit-log.md) |
| 付款（含 ECPay） | 買家 | [035](tasks/035-payment-integration.md) |
| 優惠券 | 管理員建立、買家使用 | [036](tasks/036-coupon-system.md) |
| 推薦 | 不限 | [037](tasks/037-recommendation-system.md) |
| 會員管理 | 管理員 | [074](tasks/074-phase4-3-member-admin.md) |
| 營運儀表板 | 管理員 | [095](tasks/095-phase4-5-ops-dashboard.md) |

註冊只會產生買家。第一位管理員要直接改資料庫，改完後該帳號必須重新登入（把 Email 換成已註冊的帳號）：

```bash
echo "UPDATE member SET role='ADMIN', token_version=token_version+1 WHERE email='admin@example.com'; SELECT ROW_COUNT();" | docker compose exec -T mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD exec mysql -uroot esun_shop'
```

顯示 `1` 表示成功。之後的賣家與管理員由管理員在「會員管理」指派。

---

## 🔌 第六步：API 直接測試（curl 範例）

以下都在 **Git Bash 的同一個視窗**依序執行，後面的指令會用到前面的變數。

請求內容用 `--data-binary @- <<'JSON'` 傳入。在 Windows 的 Git Bash 用 `-d '…'` 直接帶中文會變成亂碼。

所有回應都是同一個外框：`success`、`message`、`code`、`data`。以下只列出重點欄位。

### 6.1 獲取商品列表

```bash
BASE=http://localhost:8080/api
curl -s $BASE/products/available
```

### 6.2 使用者註冊

```bash
curl -s -X POST $BASE/auth/register -H "Content-Type: application/json" --data-binary @- <<'JSON'
{"email": "newuser@example.com", "password": "Test@12345"}
JSON
```

期望回應（註冊就會拿到 token，沒有 `memberId`）：

```json
{
  "success": true,
  "data": { "token": "eyJ…", "email": "newuser@example.com", "role": "BUYER" }
}
```

### 6.3 登入並取得 token

```bash
RESPONSE=$(curl -s -X POST $BASE/auth/login -H "Content-Type: application/json" --data-binary @- <<'JSON'
{"email": "newuser@example.com", "password": "Test@12345"}
JSON
)
TOKEN=$(echo "$RESPONSE" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
echo "${TOKEN:0:10}…"
```

有顯示 `eyJ` 開頭的字串就是成功。回應格式與註冊相同。

### 6.4 新增收件地址並建立訂單

下單前必須有收件地址，否則回 400「請先新增或選擇收件地址」。

```bash
curl -s -X POST $BASE/member/addresses -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" --data-binary @- <<'JSON'
{"label": "測試", "receiverName": "測試收件人", "phone": "0900-000-000", "postalCode": "100", "address": "測試路 1 號", "isDefault": true}
JSON
```

建立訂單。`requestId` 必須是小寫 UUID；沒有帶 `shippingAddressId` 時使用預設地址：

```bash
REQUEST_ID=$(node -e 'console.log(crypto.randomUUID())')
cat > /tmp/order.json <<JSON
{"requestId": "$REQUEST_ID", "items": [{"productId": "P002", "quantity": 1}, {"productId": "P003", "quantity": 2}]}
JSON
RESPONSE=$(curl -s -X POST $BASE/orders -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" --data-binary @/tmp/order.json)
echo "$RESPONSE"
ORDER_ID=$(echo "$RESPONSE" | sed -n 's/.*"orderId":"\([^"]*\)".*/\1/p')
```

期望回應（只有訂單編號，金額與狀態要用 6.6 查）：

```json
{
  "success": true,
  "data": { "orderId": "Ms20261224103015123A1B2C3" }
}
```

請求裡的 `memberId` 與 `payStatus` 會被忽略：會員取自 token，付款狀態一律從 `PENDING` 開始。

這個端點直接用請求裡的 `items`；前端結帳用的是 `POST /api/cart/checkout`，商品取自伺服器端購物車。

### 6.5 重送同一筆訂單（冪等性）

```bash
curl -s -X POST $BASE/orders -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" --data-binary @/tmp/order.json
```

回 200，`orderId` 與 6.4 **相同**。再執行一次 6.1，P002、P003 的庫存沒有再減少。

### 6.6 查詢訂單

```bash
curl -s "$BASE/orders/$ORDER_ID" -H "Authorization: Bearer $TOKEN"
```

`data` 的重點欄位：

| 欄位 | 期望值 |
|---|---|
| `price` | `18200.00`（1,200 + 8,500 × 2） |
| `status` | `CREATED`（畫面顯示「待確認」） |
| `payStatus` | `PENDING` |
| `allowedActions` | `["CANCELLED"]` |
| `items`、`timeline` | 兩項商品、一筆 `CREATED` 紀錄 |

`GET $BASE/orders` 列出自己的所有訂單。

### 6.7 錯誤情境

在指令加上 `-w "\nHTTP %{http_code}\n"` 可以看到狀態碼。例如庫存不足：

```bash
curl -s -w "\nHTTP %{http_code}\n" -X POST $BASE/orders -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" --data-binary @- <<JSON
{"requestId": "$(node -e 'console.log(crypto.randomUUID())')", "items": [{"productId": "P002", "quantity": 9999}]}
JSON
```

| 情境 | 狀態碼 | `message` |
|---|---|---|
| 庫存不足（上面的指令） | 409 | `商品庫存不足: P002` |
| 商品不存在 | 404 | `商品不存在: …` |
| 沒帶 `Authorization` | 401 | `缺少登入憑證` |
| token 無效或過期 | 401 | `登入憑證無效或已過期` |
| 登入密碼錯誤 | 401 | `帳號或密碼錯誤` |
| 查詢別人的訂單 | 404 | `找不到訂單` |
| 買家呼叫 `GET /api/seller/orders` | 403 | `權限不足` |
| `requestId` 不是小寫 UUID，或 `items` 是空的 | 400 | 以欄位名稱開頭的訊息 |

### 6.8 AI 客服 API

```bash
curl -s -X POST $BASE/support/ask -H "Content-Type: application/json" --data-binary @- <<'JSON'
{"question": "怎麼申請退換貨？"}
JSON
```

期望回應（回答與分數會變動）：

```json
{
  "success": true,
  "data": {
    "answer": "…",
    "sources": [
      { "sourceType": "faq", "sourceId": "1", "title": "如何申請退換貨？", "similarity": 0.8 }
    ]
  }
}
```

- `sourceType` 是 `product`、`faq` 或 `policy`，最多 4 筆（`RAG_TOP_K`）。
- 不帶 token 也能問。帶了**無效**的 token 會回 401，不會當成訪客。
- 空白或超過 500 字回 400；Ollama 不可用回 503。

---

## 📊 第七步：性能測試（k6 腳本）

### 7.1 安裝 k6

```powershell
winget install --id=GrafanaLabs.k6 -e
```

macOS 用 `brew install k6`。

### 7.2 執行測試套件

`bench/run-phase3-suite.py` 會自己建立拋棄式的 MySQL 容器（埠 3317）、打包並啟動後端（埠 8081）、執行 k6，再用 SQL 對帳，最後刪除容器。它不會碰開發資料庫。

執行前確認：
- 需要 Docker、Java、Maven、k6 與 Python 3
- 埠 8081 沒有被占用（demo 堆疊的 API 也用 8081）
- **目前的終端機已匯出 `JWT_SECRET`**（做法同第三步）。腳本沒有設定這個值，缺少時後端無法啟動

在專案根目錄執行全部四種情境：

```bash
python bench/run-phase3-suite.py
```

只跑其中一種，例如庫存耗盡：

```bash
python bench/run-phase3-suite.py soldout
```

| 情境 | 負載 | 通過條件 |
|---|---|---|
| `normal` | 每秒 50 筆，30 秒 | 全部 200、庫存對得上 |
| `deadlock` | 40 個虛擬使用者，30 秒，商品順序相反 | 全部 200、InnoDB 死鎖計數沒有增加 |
| `soldout` | 600 次搶 200 件 | 剛好 200 筆成功，其餘 409，庫存為 0 |
| `coupon` | 400 次搶 100 張優惠券 | 剛好 100 筆成功，其餘 409 |

四種都不允許出現 5xx。每項檢查會印出 `[PASS]` 或 `[FAIL]`，最後一行是 `RESULT: PASS`。

結果會覆寫 `bench/phase3/` 裡已納入版控的紀錄檔。不打算更新紀錄時，記得還原，不要提交：

```bash
git restore bench/phase3
```

各情境的說明與歷史數據見 [bench/PHASE3-K6.md](../bench/PHASE3-K6.md)。

> 較舊的 `bench/order-load-test.js` 與 `order-load-test-multiitem.js` 沒有建立收件地址，在目前版本下單會回 400，不要拿來驗收。

---

## 📝 第八步：重置測試資料

> ⚠️ 兩種方式都會**永久刪除**開發資料庫的所有會員與訂單，無法復原。需要保留時，先做 [9.1 的備份](#91-產生一次備份)。執行前先停止後端。

> ❌ **不要用重跑 SQL 的方式重置。** `01_schema.sql` 會先刪除部分資料表，刪到 `shop_order` 時會被 `payment` 的外鍵擋下而中斷，留下不完整的資料庫。

### 8.1 只重置資料庫（保留 Ollama 模型）

先查出 MySQL volume 的名稱：

```bash
docker volume ls --filter name=dev-mysql-data
```

名稱是「Compose 專案名_dev-mysql-data」，專案名預設是資料夾名稱，所以資料夾叫 `esun-shopping` 時就是 `esun-shopping_dev-mysql-data`。確認無誤後依序執行（把名稱換成查到的）：

```bash
docker compose rm -sf mysql
docker volume rm esun-shopping_dev-mysql-data
docker compose up -d mysql
```

MySQL 會重新執行 2.1 的初始化。完成後用 2.3 確認，再啟動後端。

### 8.2 完全清除並重新初始化

這會連同 Ollama 模型一起刪除，之後要重新下載約 6.4 GB：

```bash
docker compose down -v
docker compose up -d
```

重置後，瀏覽器留著的舊 token 會失效，重新註冊即可。

---

## 💾 第九步：備份與恢復演練

使用 `scripts/mysql-backup-restore.ps1`（Windows PowerShell）驗證「備份檔真的可以完整還原」，而不只是
「檔案被寫出來」。腳本預設操作 `esun-mysql` 容器，密碼取自容器內的環境變數，不用輸入。三種用法：

### 9.1 產生一次備份

```powershell
.\scripts\mysql-backup-restore.ps1 -Action Backup
```

預期輸出：

```
BACKUP_OK file=C:\...\backups\esun_shop-<timestamp>.sql sha256=<64碼十六進位雜湊>
```

備份檔存放在 `backups/`（已加入 `.gitignore`，因含會員/訂單資料，不可提交）。

### 9.2 還原到獨立資料庫（不覆寫來源）

`-BackupFile` 請貼上 9.1 輸出的**完整路徑**。相對路徑是以 PowerShell 程序的啟動目錄為準，不一定是目前所在的資料夾。

```powershell
.\scripts\mysql-backup-restore.ps1 -Action Restore -TargetDatabase esun_restore_check -BackupFile "C:\完整路徑\backups\esun_shop-<timestamp>.sql" -Force
```

預期輸出：`RESTORE_OK database=esun_restore_check file=…`

**安全防護**（皆為刻意設計、預期失敗，不會更動任何資料）：
- 少了 `-Force` → 直接報錯拒絕執行（Restore 會重建目標 DB，必須明確確認）。
- `-TargetDatabase` 等於來源資料庫（預設 `esun_shop`）且沒加 `-AllowSourceOverwrite` → 直接報錯拒絕，
  避免不小心覆蓋正在使用的來源資料。

確認還原後的表數，應與 2.3 相同（17 張）：

```bash
echo "SHOW TABLES;" | docker compose exec -T mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD exec mysql -uroot esun_restore_check'
```

驗證完刪除這個暫存資料庫：

```bash
echo "DROP DATABASE esun_restore_check;" | docker compose exec -T mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD exec mysql -uroot'
```

### 9.3 完整演練（Drill）——一次跑完「備份 → 還原 → 模擬損毀 → 重建還原 → 驗證 → 清理」

```powershell
.\scripts\mysql-backup-restore.ps1 -Action Drill
```

**預期輸出**（實際為一行）：

```
DRILL_OK source=esun_shop temporary=esun_restore_drill_<timestamp>
  data_sha256=<資料內容雜湊> full_sha256=<完整結構雜湊> tables=<以逗號分隔的 17 張表>
  evidence=C:\...\backups\drill-<timestamp>
```

還原與模擬損毀都只在暫存資料庫（`esun_restore_drill_<timestamp>`）進行，來源 `esun_shop` 只會被讀取。
不論成功或失敗，`finally` 區塊都會刪除暫存資料庫。還原後的資料或資料表清單和來源對不上時，腳本會報錯
中止並印出差異。演練期間不要操作網站，避免來源資料在中途改變。

`evidence` 資料夾內是資料庫的完整 dump，同樣含會員資料，用完請刪除。

腳本的設計與修正紀錄見 [024](tasks/024-phase30-backup-restore-result.md)。

---

## ⚠️ 疑難排解

### 問題 1：MySQL 無法連接，或缺少資料表

先看容器狀態與日誌：

```bash
docker compose ps mysql
docker compose logs mysql --tail 50
```

| 症狀 | 原因與解法 |
|---|---|
| Compose 顯示 `set DB_PASSWORD in .env` | `.env` 不存在或 `DB_PASSWORD` 是空的，見 1.1 |
| 後端啟動時提到無法解析 `DB_PASSWORD` 或 `JWT_SECRET` | 這個終端機沒有匯出 `.env`，見第三步 |
| `Connection refused` | MySQL 沒啟動、還在初始化，或 `DB_PORT` 不一致 |
| `Access denied` | 建立資料庫**之後**才改 `DB_PASSWORD`。密碼只在首次初始化時寫入，請改回原本的值，或依第八步重置。也可能是連到本機另外安裝的 MySQL，請改 `DB_PORT` |
| `Table 'esun_shop.…' doesn't exist` | 資料庫是舊版建立的。依編號執行 `06` 之後較新的 SQL，或依第八步重置。**不要**對既有資料庫重跑 `01_schema.sql`、`04_member.sql`、`05_password_reset_token.sql`，它們會刪除資料 |

### 問題 2：AI 客服顯示「AI 客服服務暫時無法使用」

1. 檢查 Ollama 容器：`docker compose ps ollama`
2. 確認兩個模型都已下載（見場景 8），下載後重啟後端
3. 仍然失敗時看後端日誌。第一次載入模型，或 GPU 被其他程式占用時，可能超過 30 秒逾時；可調高 `OLLAMA_TIMEOUT_SECONDS`

### 問題 3：前端顯示「商品載入失敗」

1. 檢查後端是否運行：
   ```bash
   curl -s http://localhost:8080/api/products/available
   ```
2. 後端正常但瀏覽器 F12 顯示 CORS 錯誤：確認網址是 `http://localhost:5173`，或設定 `CORS_ALLOWED_ORIGINS`
3. 後端回 500：通常是資料庫問題，見問題 1

### 問題 4：訂單無法建立

| 狀態碼 | 常見原因 |
|---|---|
| 400 | 沒有收件地址、購物車是空的，或優惠券未開始、已過期、未達最低消費 |
| 401 | 未登入，或 token 失效（見問題 5） |
| 404 | 商品已下架、收件地址不存在，或優惠碼不存在 |
| 409 | 庫存不足、優惠券已領完或達個人上限；顯示 `System busy, please try again later` 是鎖競爭，可再試一次 |
| 500 | 資料庫或程式錯誤，看**執行後端的終端機**日誌（開發堆疊的 Compose 沒有後端服務） |

### 問題 5：突然被登出，顯示「登入已失效，請重新登入」

- Token 預設有效期 **1 小時**，可用 `JWT_EXPIRATION_MS`（毫秒）調整
- 帳號被停用、角色被變更、資料庫重置或 `JWT_SECRET` 改變，也會讓舊 token 立即失效
- 重新登入即可取得新 token

---

## 🎯 測試檢查清單

- [ ] **後端啟動**：日誌出現 `Started EsunShoppingApplication`
- [ ] **前端啟動**：http://localhost:5173 可訪問
- [ ] **資料庫**：`SHOW TABLES;` 列出 17 張表
- [ ] **商品查詢**：首頁顯示 3 種商品，庫存為 5、50、20
- [ ] **使用者認證**：註冊後自動登入；登出、登入正常
- [ ] **收件地址**：沒有地址時不能建立訂單
- [ ] **單商品訂單**：建立成功，狀態「待確認」，庫存正確扣減
- [ ] **多商品訂單**：總金額 NT$125,900，庫存正確扣減
- [ ] **庫存不足**：畫面過期時下單回 409
- [ ] **冪等性**：同一個 `requestId` 送兩次，`orderId` 相同，庫存只扣一次
- [ ] **取消訂單**：狀態變「已取消」，庫存退回
- [ ] **沙盒付款**：失敗後可重新付款並成功（若設定 `PAYMENT_PROVIDER=sandbox`）
- [ ] **AI 客服**：收到回答與參考來源（若 Ollama 啟用）
- [ ] **API 直接測試**：第六步各端點的狀態碼正確
- [ ] **性能測試**：`run-phase3-suite.py` 最後顯示 `RESULT: PASS`
- [ ] **資料重置**：重置後商品庫存恢復為 5、50、20
- [ ] **備份與恢復演練**：`-Action Drill` 回傳 `DRILL_OK`，暫存資料庫已清理

---

## 🔍 待實測

以下由原始碼推得，更新本文件時沒有實際操作：

| 項目 | 為什麼還不能確定 |
|---|---|
| `LLM_PROVIDER=none` 時後端無法啟動 | 由 `LlmClient` 的條件註冊推得，沒有啟動過 |
| 2.3、9.2 與升級管理員的 `docker compose exec` 指令 | 只用替代 shell 驗證過引號與管線，沒有對真實容器執行 |
| 場景 5B：兩個視窗的提示訊息與順序 | 由前後端程式碼推得 |
| 場景 6B：離線後「重試未確認訂單」 | 由前端程式碼推得 |
| 第七步：匯出 `JWT_SECRET` 後，測試套件能完整跑完 | 只對照腳本與設定，沒有執行 |
| 8.1：只刪除 MySQL volume 的重置流程 | 依 Compose 設定寫成，沒有執行 |

---

## 📞 更多幫助

- **專案總覽與設定**：[README.md](../README.md)
- **API 詳情**：後端啟動後開 http://localhost:8080/swagger-ui.html
- **任務記錄**：[docs/tasks/](tasks/) 記錄了各階段的實作細節
- **目前狀態與限制**：[project-state.md](project-state.md)
