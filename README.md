# ESUN Shopping Demo — Advanced Edition

[![CI](https://github.com/WhiteHot0321/esun-shopping-demo/actions/workflows/ci.yml/badge.svg?branch=advanced-v2)](https://github.com/WhiteHot0321/esun-shopping-demo/actions/workflows/ci.yml)

Spring Boot + Vue + MySQL 的購物車／電商示範專案。起初依玉山銀行 2026 年 Java 後端實作題設計，之後延伸成一個專注於**交易一致性、並行控制、可觀測性與可部署性**的工程練習專案。

**主要特色**
- 多商品訂單、庫存扣減、Stored Procedure、Transaction 一致性（原題需求）
- JWT 認證（BUYER / SELLER / ADMIN）、購物車、地址簿、優惠券、商品評論、推薦
- 訂單冪等（`requestId`）+ 固定加鎖順序 + 死鎖自動重試；Redis 庫存預扣，故障時降級為只用資料庫
- 金流：ECPay 整合、簽章驗證、重複回呼防護
- 稽核日誌、訂單狀態流程、賣家／管理員後台
- 商品 AI 客服（本機 Ollama RAG）
- 可觀測性：Correlation ID、JSON 日誌、Prometheus / Grafana / 告警規則
- 工程化：Testcontainers 整合測試、GitHub Actions CI、映像漏洞掃描與 SBOM、Flyway migration

> **目前狀態與限制**：核心功能與測試已完成。部署管線（`scripts/deploy-vm.sh` + CI `deploy` job）已寫好並以 stub 測試，**但還沒有在真實主機上跑過**；ECPay 的真實 stage 付款與回呼沒有驗證過（2026-12-29 決定不做），只有自動化測試。最新的驗證紀錄見 [docs/project-state.md](docs/project-state.md)。

---

## 快速體驗（Docker，約 3 分鐘）

只需要 Docker，不用 `.env`、不用安裝 Java / Node / MySQL：

```bash
docker compose -f docker-compose.demo.yml up --build
```

| 項目 | 網址 |
|---|---|
| 商城前端 | http://localhost:8080 |
| Swagger UI | http://localhost:8081/swagger-ui.html |

首次啟動會自動建立資料庫並匯入範例商品。要清空資料重來：`docker compose -f docker-compose.demo.yml down -v`。

> ⚠️ 這是**本機展示用**：後端以預設（非 prod）profile 執行，JWT 金鑰與資料庫密碼是 `docker-compose.demo.yml` 內公開的拋棄式值（程式本身沒有任何內建密碼），因此兩個埠都只綁定 `127.0.0.1`。
> 付款使用沙盒模式：在「我的訂單」按「前往付款」後，用「模擬付款成功／失敗」按鈕走完流程，不會真的扣款。
> 為了保持輕量，展示堆疊不含 Redis 與 Ollama（庫存改走資料庫扣減、AI 客服顯示不可用）。
> 對外部署請改用 `docker-compose.prod.yml` 與自己的 `.env.prod`（見下方「正式環境」）。可改埠：`DEMO_PORT`、`DEMO_API_PORT`。

---

## 專案結構

```
esun-shopping/
├─ backend/                      Spring Boot 後端（Controller / Service / Repository 三層）
│  ├─ src/main/java/com/esun/shop/
│  │  ├─ controller/  service/  repository/  model/  dto/
│  │  ├─ security/               JWT 驗證 filter
│  │  ├─ monitoring/             Correlation ID、health 與 metrics
│  │  └─ llm/                    AI 客服（Ollama / Claude 介面）
│  ├─ src/main/resources/db/migration/   Flyway migration（正式環境用）
│  ├─ DB/                        開發用 SQL（schema、範例資料、Stored Procedure、後續 migration）
│  └─ Dockerfile
├─ frontend/                     Vue 3 + Vite SPA；Dockerfile 以 Caddy 提供靜態檔並反向代理 /api
├─ docker-compose.yml            開發：MySQL + Redis + Ollama
├─ docker-compose.demo.yml       展示：MySQL + 後端 + 前端（一鍵）
├─ docker-compose.prod.yml       正式：Caddy + 後端 + MySQL + Redis + Ollama（另有 monitoring / alerting / tunnel overlay）
├─ monitoring/                   Prometheus、Alertmanager、Grafana 設定
├─ scripts/                      部署、備份、初始化腳本與其測試
├─ bench/                        k6 負載測試與 SQL 效能量測
└─ docs/                         架構圖、runbook、安全文件、各階段任務紀錄（docs/tasks）
```

---

## 技術棧

| 層 | 技術 |
|---|---|
| Frontend | Vue 3、Vite、Axios、Vitest |
| Backend | Java 17、Spring Boot 4.1、Spring JDBC、Bean Validation、自訂 JWT filter（jjwt）+ spring-security-crypto（BCrypt） |
| Database | MySQL 8（Stored Procedure、Flyway） |
| Cache / AI | Redis（庫存預扣，可選）、Ollama（AI 客服，可選） |
| 測試 | JUnit 6、Mockito、Testcontainers（真實 MySQL / Redis）、JaCoCo、k6 |
| 營運 | Docker Compose、Caddy、GitHub Actions、Trivy、Prometheus、Grafana |

---

## 系統功能

- **商品**：新增／編輯／下架、圖片上傳、庫存管理、批次匯入、評分與評論（驗證購買、一人一評、賣家審核）、推薦
- **訂單**：多商品訂單、自動計算小計與總價、優惠券、訂單狀態流程（含取消並回補庫存）、買家／賣家／管理員三種視角；編號格式 `Ms` + 毫秒級時間戳 + 6 碼隨機英數（例如 `Ms20260829101514222FWFTQW`）
- **會員**：註冊登入（BCrypt）、忘記／重設密碼、個人資料、收件地址簿、角色管理與停用帳號（管理員）
- **購物車與結帳**：購物車持久化、`requestId` 冪等防重送、固定加鎖順序與死鎖重試
- **付款**：provider 可切換（`none` / `sandbox` / `ecpay`）、簽章驗證的回呼、重複回呼處理
- **後台**：稽核日誌、優惠券管理、會員管理
- **AI 客服**：以商品與 FAQ 做 RAG 問答（見下方）

---

## 系統架構

![esun-shopping 系統架構](docs/architecture.svg)

**核心設計**：
- **Frontend**：Vue 3 SPA，透過 REST + JWT 呼叫後端；正式環境由 Caddy 同源代理 `/api`，前端不需寫死後端網址
- **Backend**：Spring Boot 三層式架構，RBAC 角色權限、訂單冪等防重送、死鎖自動重試
- **Data**：MySQL（交易與庫存）、Redis（庫存預扣 + 故障降級）、Ollama（RAG 客服問答）
- **CI/CD**：GitHub Actions 跑測試、建置、映像掃描、發布至 GHCR；Docker Compose 提供開發、展示、正式三種啟動方式

### 設計決策

| 問題 | 做法 | 為什麼 |
|---|---|---|
| 重送訂單會重複扣庫存 | 結帳帶 `requestId`（UUID），資料庫唯一約束；重試回傳原訂單，內容不同則回 409 | 網路逾時後前端重送是常態，不能靠前端不重送 |
| 多商品同時扣庫存會死鎖 | 依 `productId` 排序加鎖，仍死鎖時自動重試 | 固定順序消除常見死鎖，重試處理剩下的 |
| 庫存熱點延遲 | Redis Lua 預扣庫存；Redis 故障時降級為只用資料庫 | 快取不能成為單點故障；資料庫仍是最終依據 |
| 買家自己宣稱「已付款」 | 訂單一律從 `PENDING` 開始；只有驗證簽章的付款回呼能改狀態；金額由伺服器計算 | 不信任客戶端傳來的付款狀態與價格 |
| 停用／降權後舊 token 仍可用 | 會員有 `token_version`，每次請求檢查；變更角色或停用即讓舊 token 失效 | JWT 預設無法撤銷，需要伺服器端的失效機制 |
| 應用程式不該有 DDL 權限 | 正式環境由一次性的 Flyway `migrate` 服務以 root 建 schema，後端只用資料讀寫權限（無 DDL）的帳號 | 應用被入侵時無法改 schema |
| 設定錯誤要早點失敗 | `prod` profile 啟動時檢查（JWT 長度、弱密碼、CORS、金流設定），程式碼內沒有任何內建密碼 | 寧可啟動失敗，也不要帶著公開的預設值上線 |
| 出事要查得到 | 每個請求帶 Correlation ID（回應標頭 + 日誌 MDC）；正式環境輸出 JSON 日誌；Prometheus 指標與告警規則 | 見 [docs/runbook-incident.md](docs/runbook-incident.md) |
| 依賴有漏洞 | CI 以 Trivy 擋 HIGH/CRITICAL；例外必須有負責人與到期日（`.trivyignore.yaml`） | 例外到期會被提醒，不會永久被忽略 |
| 時間差 8 小時 | **時區約定：資料庫、JVM、JDBC 一律 Asia/Taipei，資料庫存的是台北本地時間**（無時區的 `DATETIME`）。MySQL 以 `--default-time-zone=+08:00` 啟動，後端映像以 `-Duser.timezone=Asia/Taipei` 啟動，JDBC 帶 `serverTimezone=Asia/Taipei`，Jackson 也是 Asia/Taipei | `DEFAULT CURRENT_TIMESTAMP` 由資料庫時鐘決定；MySQL 容器預設 UTC 時，訂單時間會比台北早 8 小時（JVM 也是 UTC 時早 16 小時）。例外：密碼重設 token 明寫 UTC（`UTC_TIMESTAMP()`），與此約定無關。已存在的 MySQL volume 不會自動換算舊資料，展示環境請 `docker compose -f docker-compose.demo.yml down -v` 重建；詳見 [docs/tasks/092-timezone-taipei.md](docs/tasks/092-timezone-taipei.md) |

---

## API

### 互動式 API 文件（Swagger UI / OpenAPI）

後端啟動後（預設 `http://localhost:8080`；快速體驗的 demo 堆疊為 `http://localhost:8081`）：

| 網址 | 內容 |
|------|------|
| `/swagger-ui.html` | Swagger UI：依模組分組（認證、商品、訂單、付款…），可直接試打 |
| `/v3/api-docs` | OpenAPI 3 JSON（`/v3/api-docs.yaml` 為 YAML），可匯入 Postman / 產生 client |

- 文件由 Controller 上的 `@Tag` / `@Operation` 與 Spring MVC 對應自動產生，改 API 後重啟即更新，不需另外維護文件。
- 需要登入的 API 已標上鎖頭：先 `POST /api/auth/login` 取得 token，按右上角 **Authorize** 貼上（不必加 `Bearer`）。公開路由的判定與 `JwtAuthFilter` 共用同一份規則，文件不會與實際驗證漂移。
- 角色限制（BUYER / SELLER / ADMIN）寫在每個 API 的摘要中；實際檢查仍在後端 Controller。
- **正式環境請設 `API_DOCS_ENABLED=false`**：文件端點會直接回 404（預設為開啟，方便本機開發）。

### 端點總覽

除下列公開路由外，所有 `/api/**` 都需要 `Authorization: Bearer <token>`（公開規則集中在 `JwtAuthFilter.isPublicRoute`，Swagger 文件共用同一份）：註冊／登入／忘記與重設密碼、付款回呼、AI 客服、`GET /api/products/available`、商品評論與推薦的讀取。

| 模組 | 路徑 |
|---|---|
| 認證 | `/api/auth/*`（register、login、forgot-password、reset-password、change-password） |
| 商品 | `/api/products/*`、`/api/admin/products/*`、`/api/seller/products/*` |
| 購物車 | `/api/cart/*`（含 checkout、coupon-preview） |
| 訂單 | `/api/orders/*`、`/api/seller/orders/*`、`/api/admin/orders/*` |
| 付款 | `/api/orders/{id}/payment`、`/api/payments/*` |
| 會員 | `/api/member/profile`、`/api/member/addresses/*`、`/api/admin/members/*` |
| 評論／推薦 | `/api/products/{id}/reviews`、`/api/seller/reviews/*`、`/api/recommendations` |
| 優惠券／稽核 | `/api/admin/coupons/*`、`/api/admin/audit-logs` |
| AI 客服 | `POST /api/support/ask` |

完整、可試打的清單以 Swagger UI 為準。

### 新增商品
POST /api/products

```json
{
  "productId": "P004",
  "productName": "藍牙耳機",
  "price": 1990,
  "quantity": 10
}
```

---

### 查詢可購買商品
GET /api/products/available

---

### 建立訂單
POST /api/orders（需登入）

```json
{
  "requestId": "550e8400-e29b-41d4-a716-446655440000",
  "shippingAddressId": 1,
  "couponCode": "（可省略的優惠券代碼）",
  "items": [
    { "productId": "P002", "quantity": 2 },
    { "productId": "P003", "quantity": 1 }
  ]
}
```

- 訂單所屬會員由 JWT 決定；請求中的 `memberId` 為了相容仍可傳，但會被忽略。`payStatus` 同樣被忽略：訂單一律從 `PENDING` 開始，只能經驗證簽章的付款回呼改變。
- 下單前會員必須先有收件地址（`POST /api/member/addresses`，欄位 `label`、`receiverName`、`phone`、`postalCode`、`address`、`isDefault`），否則回 400「請先新增或選擇收件地址」；`shippingAddressId` 未帶時使用預設地址。
- `couponCode` 可省略；折扣金額由伺服器計算，客戶端只提供代碼。
- `requestId` 必須是小寫 canonical UUID。前端同一次結帳的網路或 HTTP 失敗重試時，請保留完全相同的 request payload 與 `requestId`；若訂單已建立，重試會以 HTTP 200 回傳原本的 `orderId`，不會再次扣庫存。若結帳結果未確認，修改購物車內容前應先使用原本的 payload 與 `requestId` 重試並確認結果；同一個 `requestId` 不能被其他會員使用，也不能換內容：商品、數量、收件地址或優惠碼和原訂單不同時回 **409**，不會建立新訂單。`/api/cart/checkout` 不帶商品清單，所以只比對地址與優惠碼。

---

## 本機執行方式

### 1. 建立資料庫

最簡單的方式是用開發用的 Compose 啟動 MySQL（首次啟動會自動執行 `backend/DB/` 下的 SQL；需要先完成下一步的 `.env`，裡面要有 `DB_PASSWORD`）。若改用自己安裝的 MySQL，請手動建立 schema 並依序執行下列檔案：

```sql
CREATE DATABASE esun_shop;
```

依序執行：

- backend/DB/01_schema.sql
- backend/DB/02_data.sql
- backend/DB/03_stored_procedures.sql

既有資料庫請另外執行一次可追加的 migration `backend/DB/04_add_order_request.sql`，不要重新執行會刪除資料表的 `01_schema.sql`。以下命令適用於 Bash／Git Bash（PowerShell 不支援此處的 `<` shell 輸入重導向）。使用目前 Docker Compose 的 `mysql` service 時，可在專案根目錄執行：

```bash
docker compose exec -T mysql mysql -uroot -p"$DB_PASSWORD" esun_shop < backend/DB/04_add_order_request.sql
```

也可直接連線到 MySQL 執行：

```bash
mysql -h localhost -P "${DB_PORT:-3306}" -uroot -p"$DB_PASSWORD" esun_shop < backend/DB/04_add_order_request.sql
```

---

### 2. 設定資料庫連線

資料庫連線設定（port、帳號、密碼）已改為讀取環境變數，`docker-compose.yml` 與 `application.yml` 共用同一份設定，避免兩邊設定不一致。

複製環境變數範本並依需要調整：

```bash
cp .env.example .env
```

`.env` 內容：

```
DB_NAME=esun_shop
DB_PASSWORD=（自行填入，不可留空）
DB_PORT=3306
DB_HOST=localhost
DB_USERNAME=root
SERVER_PORT=8080
JWT_SECRET=（至少 32 bytes，自行產生，例如 openssl rand -base64 48）
```

`.env` 已列入 `.gitignore`，不會被提交，可自行填入本機密碼。

若用 Docker 啟動 MySQL，`docker compose` 會自動讀取根目錄的 `.env`：

```bash
docker compose up -d
```

> ⚠️ **Spring Boot 不會自動讀取 `.env`。** 若後端不透過 Docker、直接用 `mvn` 或 IDE 啟動，必須先把 `.env` 匯出成環境變數（做法見下方「3. 啟動後端」），否則後端會因為缺少 `DB_PASSWORD`、`JWT_SECRET` 而無法啟動（這兩項刻意沒有預設值，避免倉庫裡出現公開的密碼／簽章金鑰）；`DB_HOST`、`DB_PORT` 等非機密設定仍有預設值（`localhost:3306`、`root`）。
>
> 若你的 `.env` 改過 `DB_PORT`（例如本機 3306 已被原生 MySQL 佔用，改用 3310），漏了這一步後端就會連到錯誤的資料庫，前端會顯示「商品載入失敗」、「資料庫操作失敗」，請見 [常見問題](#常見問題)。

---

### 3. 啟動後端

先把 `.env` 匯出成環境變數，**再**啟動後端（環境變數只對當前終端機生效，每開一個新終端機都要重做一次）。

PowerShell：

```powershell
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s][^=]*=' } | ForEach-Object { $k,$v = $_ -split '=',2; Set-Item "env:$($k.Trim())" $v.Trim() }
cd backend
mvn spring-boot:run
```

Bash／Git Bash：

```bash
set -a; source <(tr -d '' < .env); set +a   # tr 去掉 Windows 換行，否則變數值會帶著 
cd backend
mvn spring-boot:run
```

或打包後執行（同樣要先匯出環境變數）：

```bash
cd backend
mvn clean package
java -jar target/shopping-backend-1.0.0.jar
```

用 IDE 啟動時，改在 Run Configuration 的環境變數中設定 `.env` 的內容（至少 `DB_PORT`、`DB_PASSWORD`）。

後端啟動時會把 JVM 預設時區固定為 `Asia/Taipei`（`EsunShoppingApplication`），Maven、`java -jar`、IDE 與 Compose 行為一致，不受主機時區影響；MySQL 端請使用 `--default-time-zone=+08:00`（本專案的 compose 已設定）。若你自備 MySQL，需讓連線的 session 時區實際為 `+08:00`（例如伺服器設 `--default-time-zone=+08:00`），否則資料庫預設時間（訂單、歷程等）會用伺服器的時區寫入。

後端預設：

http://localhost:8080

---

### 4. 啟動前端

```bash
cd frontend
npm install
npm run dev
```

前端預設：

http://localhost:5173

---

### 常見問題

**前端一開就顯示「商品載入失敗」／「資料庫操作失敗」**

前端能開、但商品列表、收件地址、推薦都載入失敗（`GET /api/products/available` 回 500），通常是後端與資料庫沒接對，依序檢查：

1. **後端連錯資料庫**：沒有匯出 `.env` 就啟動，後端會套用預設值 `localhost:3306`。若本機 3306 被原生 MySQL 佔用（Docker 的 MySQL 在 `.env` 指定的其他埠，如 3310），會因帳密不符連線失敗。解法：依「3. 啟動後端」匯出 `.env` 後重啟。
2. **資料庫 schema 落後**：後端日誌出現 `Table 'esun_shop.xxx' doesn't exist`，代表既有資料庫缺新版本的資料表。請依序執行 `backend/DB/` 下編號較新的 migration（`06_member_profile.sql` 之後皆可重複執行）。**不要**對既有資料庫重跑 `01_schema.sql`、`04_member.sql`、`05_password_reset_token.sql`，它們會先 `DROP TABLE` 清掉資料。

### 正式環境（`prod` profile）設定

以 `SPRING_PROFILES_ACTIVE=prod` 啟動時，安全相關設定**沒有預設值**，缺少就無法啟動；另有啟動檢查會拒絕過弱或僅限開發用的值（錯誤訊息只點名設定，不會印出值）：

| 環境變數 | 說明 | 啟動檢查 |
|---|---|---|
| `JWT_SECRET` | JWT 簽章密鑰 | 至少 32 bytes，不可是 `dev-only` 開頭的開發值 |
| `DB_HOST` `DB_NAME` `DB_USERNAME` `DB_PASSWORD` | 資料庫連線 | 密碼不可空白或為常見預設（如 `123456`） |
| `REDIS_HOST` `REDIS_PASSWORD` | Redis | 啟用 `STOCK_REDIS_ENABLED=true` 時必須有密碼 |
| `CORS_ALLOWED_ORIGINS` | 允許呼叫 API 的前端來源，逗號分隔，如 `https://shop.example.com` | 必填；不接受 `*`、路徑或非 http(s) |
| `PAYMENT_PROVIDER` | `none`（預設）或 `ecpay` | 禁止 `sandbox`；`ecpay` 需 `ECPAY_*` 全部設定 |
| `PAYMENT_TIMEOUT_MINUTES` | 未付款訂單幾分鐘後自動取消 | 預設 `0`（不取消），最小 `5`。開啟後，更早的未付款訂單也會在下次檢查時取消 |
| `API_DOCS_ENABLED` | Swagger／OpenAPI | prod 預設 `false`（404） |
| `MANAGEMENT_PORT` | 健康檢查埠，預設 `8081` | 不應對外發布 |

健康檢查僅在獨立的 management 埠提供（`/actuator/health/liveness`、`/actuator/health/readiness`，不含細節），主埠不提供。readiness 檢查資料庫；Redis 不列入，因為庫存快取設計上會降級回資料庫。`DB_USE_SSL` 預設 `false`，僅適用於與資料庫同一私有網路的部署。

---

## 測試方式

**自動化測試**（需要 Docker，整合測試用 Testcontainers 啟動真實 MySQL / Redis）：

```bash
cd backend && mvn test        # 單元 + 整合測試，並檢查 JaCoCo 覆蓋率門檻（4 個核心 service ≥ 80%）
cd frontend && npm test       # Vitest + node:test
```

重點涵蓋：訂單建立／冪等／回滾、庫存並行與真實死鎖重試、Redis 故障降級、付款回呼（含 ECPay 簽章）、權限邊界、正式環境設定檢查、Flyway 採用既有 schema。CI（[.github/workflows/ci.yml](.github/workflows/ci.yml)）在每個 PR 執行上述測試，以及設定驗證、映像建置與漏洞掃描。

**手動測試**：見 [docs/MANUAL_TESTING_GUIDE.md](docs/MANUAL_TESTING_GUIDE.md)，或用「快速體驗」啟動後透過前端畫面操作。

**負載測試**：`bench/` 內有 k6 腳本（正常、死鎖壓力、缺貨、優惠券），說明見 [bench/README.md](bench/README.md)。

---

## 維運與部署

- **正式環境**：`docker-compose.prod.yml` + 自己的 `.env.prod`（由 `.env.prod.example` 複製，不會提交）。只有 Caddy 對外開 80/443；後端以非 root、唯讀檔案系統、移除 capabilities 執行。
- **監控**：疊加 `docker-compose.monitoring.yml`（Prometheus、Alertmanager、Grafana，只綁 127.0.0.1）；告警規則與事故處理見 [docs/runbook-incident.md](docs/runbook-incident.md)。
- **備份與機密輪替**：`scripts/mysql-backup.sh`；流程見 [docs/security/secrets-and-rotation.md](docs/security/secrets-and-rotation.md)。
- **部署**：CI 在 `advanced-v2` 發布映像到 GHCR 並可透過 SSH 部署到 VM（含健康檢查與自動回滾）。`deploy` job 預設**不啟用**，需設定 repository variable `DEPLOY_ENABLED=true`；細節見 [docs/tasks/075-phase33-18-b3-deploy-pipeline-prompts.md](docs/tasks/075-phase33-18-b3-deploy-pipeline-prompts.md)。

---

## Transaction 說明

建立訂單流程：

1. 建立訂單主檔
2. 建立訂單明細
3. 扣減商品庫存

若任一流程失敗，透過 `@Transactional` 自動 rollback，確保資料一致性。

---

## Stored Procedure

使用 Stored Procedure：

- sp_add_product
- sp_get_available_products
- sp_decrease_stock

---

## 安全性說明

SQL Injection  
- 使用 JdbcTemplate / SimpleJdbcCall  
- 所有查詢採參數化方式  
- 未使用動態 SQL 字串拼接  

XSS  
- 後端對商品名稱進行 HTML escape  
- 前端使用 Vue template rendering  
- 未使用 v-html 直接渲染輸入資料  

Transaction  
- 建立訂單使用 @Transactional  
- 避免多表異動資料不一致  

---

## 三層式架構

- Controller  
- Service  
- Repository  

分離業務邏輯與資料存取。

---

## 重置測試資料

若測試後資料被修改，可依序重新執行：

backend/DB/01_schema.sql
backend/DB/02_data.sql

`01_schema.sql` 會先 DROP 既有資料表再重建，`02_data.sql` 會重新寫入初始測試資料，
兩者依序執行即可還原初始測試資料，無需額外的 reset.sql。

---

## 商品 AI 客服（RAG）

新增一個唯讀的「AI 客服」功能：使用者以自然語言提問 → 系統用 RAG 從商品、常見問答與購物政策文件中檢索相關資料 → LLM 根據檢索到的資料回答，並附上引用來源；**已登入**的會員另外可以問自己的訂單狀態（見下方「訂單查詢」）。預設使用本機 Ollama（免費、離線可用），介面設計成之後可平滑切換為 Claude API。

> **展示堆疊不含 Ollama。** `docker-compose.demo.yml` 沒有 Ollama 服務，且設定 `LLM_INDEXING_ENABLED=false`，所以在展示環境中 AI 客服會回 503（前端顯示錯誤訊息與「重新詢問」），其他購物功能不受影響。要試用客服，請用開發堆疊 `docker-compose.yml`（含 Ollama 容器）或在本機安裝 Ollama，再依下方步驟下載模型。

### 啟動 Ollama 並下載模型

兩個模型合計約 6.4 GB（`qwen3:8b` 約 5.2 GB、`bge-m3` 約 1.2 GB），第一次下載需要一些時間。

```bash
# 方式一：本機安裝的 Ollama
ollama serve                  # 若已以系統服務執行可略過
ollama pull qwen3:8b
ollama pull bge-m3

# 方式二：開發堆疊的 Ollama 容器
docker compose up -d ollama
docker exec esun-ollama ollama pull qwen3:8b
docker exec esun-ollama ollama pull bge-m3

# 確認模型已就緒
curl -s http://localhost:11434/api/tags
```

預設模型：對話 `qwen3:8b`（支援 tool calling；請求帶 `think: false` 關閉思考以降低延遲）、embedding `bge-m3`（多語、1024 維）。可用 `OLLAMA_CHAT_MODEL` / `OLLAMA_EMBED_MODEL` 覆寫。

### 設定（環境變數）

以 `backend/src/main/resources/application.yml` 為準；範例值見 `.env.example`。

| 環境變數（屬性） | 預設 | 說明 |
|---|---|---|
| `LLM_PROVIDER`（`llm.provider`） | `ollama` | `ollama` 或 `claude`（後者目前為 stub，回 501） |
| `LLM_INDEXING_ENABLED`（`llm.indexing.enabled`） | `true` | 啟動時是否建立／更新 embedding 索引；展示堆疊設為 `false` |
| `OLLAMA_BASE_URL`（`llm.ollama.base-url`） | `http://localhost:11434` | Ollama 位址；開發堆疊的埠可用 `OLLAMA_PORT` 改 |
| `OLLAMA_CHAT_MODEL`（`llm.ollama.chat-model`） | `qwen3:8b` | 對話模型（訂單查詢需要支援 tools 的模型） |
| `OLLAMA_EMBED_MODEL`（`llm.ollama.embed-model`） | `bge-m3` | embedding 模型；更換後不同模型的向量會自動重建 |
| `OLLAMA_TIMEOUT_SECONDS`（`llm.ollama.timeout-seconds`） | `30` | 每次呼叫 Ollama 的逾時秒數 |
| `RAG_TOP_K`（`llm.rag.top-k`） | `4` | 每題提供給模型的資料筆數 |
| `RAG_MODE`（`llm.rag.mode`） | `vector` | `vector` / `hybrid` / `bm25`，其他值啟動失敗 |
| `RAG_HYBRID_CANDIDATES`（`llm.rag.hybrid.candidates`） | `5` | hybrid：每個檢索器取前幾名進入融合 |
| `RAG_HYBRID_RRF_K`（`llm.rag.hybrid.rrf-k`） | `60` | hybrid：RRF 的 k |
| `RAG_HYBRID_BM25_WEIGHT`（`llm.rag.hybrid.bm25-weight`） | `0.5` | hybrid：BM25 權重（向量權重為 1） |
| （`llm.support.max-tool-rounds`） | `2` | 已登入時最多幾輪工具呼叫，只接受 0–2 |
| `ANTHROPIC_API_KEY`（`llm.claude.api-key`） | 空 | 僅 `LLM_PROVIDER=claude` 時需要；請放在不進版控的 `.env`，不要寫進 repo |

後端啟動時（`EmbeddingIndexRunner`）會掃描 `product`、`faq` 資料表與政策文件 `backend/src/main/resources/support/policies/*.md`（依 `##` 切段，內容為依 FAQ 改寫的範例），為尚未建立、內容或來源資料已更新、或由不同 embedding 模型產生的項目呼叫 embedding API 並寫入 `doc_embedding` 表（每列記錄 `embed_model`）；若 Ollama 尚未啟動，索引會略過並記錄警告，不影響其餘功能正常啟動。

檢索模式 `RAG_MODE`（`llm.rag.mode`）：`vector`（預設）、`hybrid`（BM25 關鍵字 + 向量，以 Reciprocal Rank Fusion 融合；`RAG_HYBRID_CANDIDATES` / `RAG_HYBRID_RRF_K` / `RAG_HYBRID_BM25_WEIGHT` 預設 5 / 60 / 0.5）、`bm25`；取前 `RAG_TOP_K`（預設 4）筆。不同模型產生的向量不會互相比較。預設選 `vector` 是因為在 30 題離線評估中，調整後最好的 hybrid 也只追平 vector 的 recall@4、MRR 仍較低。

### 檢索評估

本機 Ollama 0.40.21 + `bge-m3`，語料 29 筆（3 商品 + 10 FAQ + 16 政策段落），30 題（20 題改寫式語意問題 + 10 題關鍵字問題），每題列出所有可回答的來源：

| 模式 | recall@4 | MRR@10 |
|---|---|---|
| **`vector`（預設）** | **0.989** | **1.000** |
| `hybrid`（預設參數：candidates 5、k 60、BM25 權重 0.5） | 0.989 | 0.983 |
| `hybrid`（原設計參數：candidates 20、k 60、權重 1.0） | 0.872 | 0.869 |
| `bm25` | 0.739 | 0.753 |

`bge-m3` 在關鍵字題已全對，BM25 能補的空間有限，在改寫題反而帶來雜訊。題目與語料都很小、由實作者撰寫，差異來自少數幾題；語料變大或出現大量型號、代碼時應重新評估 hybrid。完整 12 組參數表、每題結果與重跑方式（`mvn test -Drag.eval=true -Dtest=RetrievalEvaluationTest`，需本機 Ollama，CI 不跑）見 `docs/tasks/090-rag-support-hybrid-and-order-tools.md`。

### 實機量測（RTX 3060 Ti 8 GB）

預設設定、本機 Ollama 0.40.21，10 題固定問題連跑 3 輪：一次模型呼叫的問題約 1.5–2.5 秒，訂單問題（工具呼叫 + 第二次模型呼叫）約 3.5–3.9 秒，冷啟動第一題 5.3 秒（模型檔已在系統快取）。兩個模型同時常駐 GPU，VRAM 峰值 7249 / 8192 MiB、沒有 CPU offload。若有其他程式（例如遊戲）同時佔用 GPU，模型會反覆換入換出，請求會超過 30 秒逾時而回 503。逐題回答、限制與觀察見 `docs/tasks/090-rag-support-hybrid-and-order-tools.md` 的 R3 段。

### 訂單查詢（需登入）

- 請求帶有效的 `Authorization: Bearer <JWT>` 時，後端才會提供兩個**唯讀**工具給模型：`get_order_status(order_id)` 與 `list_my_recent_orders(limit ≤ 5)`。會員身分一律取自 JWT，模型給的會員 id／email 會被忽略；查別人的或不存在的訂單都回同樣的「找不到此訂單」。工具不能取消、付款或修改任何資料。
- 未帶 `Authorization`：照常回答商品與政策問題；問到訂單時模型會請使用者先登入（這條路徑沒有工具）。
- 帶了 `Authorization` 但無效（過期、簽章錯、會員被停用或角色變更後撤銷的舊 token、非 Bearer 格式或空值）：回 **401**，不會默默降級成匿名。前端 `api.js` 會清除本地 token 並觸發 `auth-expired`，客服視窗提示「登入已失效，請重新登入」。
- 訂單內容只出現在模型的文字回答中，`sources` 不含訂單條目。

> 既有的開發資料庫（已建立的 `esun-shopping_dev-mysql-data` volume）不會重跑 initdb，需手動套用一次 `backend/DB/17_rag_policy_source.sql`（可重複執行）；Flyway 環境由 `V3__rag_policy_source.sql` 自動套用。
>
> 同樣地，營運儀表板的查詢索引要手動套用一次 `backend/DB/18_ops_dashboard_indexes.sql`（可重複執行）；Flyway 環境由 `V4__ops_dashboard_indexes.sql` 自動套用。
>
> 舊資料修正（付款 FAQ 的「貨到付款」、被存成 `&lt;` 的商品名稱）要手動套用一次 `backend/DB/19_demo_p2_data_fixes.sql`；Flyway 環境由 `V5__demo_p2_data_fixes.sql` 自動套用。
>
> 稽核表防竄改（禁止 UPDATE／DELETE 的 trigger）要以 root 手動套用一次 `backend/DB/20_audit_log_append_only.sql`（可重複執行）；Flyway 環境由 `V6__audit_log_append_only.sql` 自動套用。

### API 範例

```
POST /api/support/ask
{
  "question": "有沒有防水的商品？"
}
```

```json
{
  "success": true,
  "data": {
    "answer": "根據目前商品資料……",
    "sources": [
      { "sourceType": "product", "sourceId": "P003", "title": "真愛密碼項鍊", "similarity": 0.87 }
    ]
  }
}
```

`sources[].similarity` 沿用舊欄位名稱，內容是目前檢索模式的分數（vector 為餘弦相似度、hybrid 為 RRF 分數、bm25 為 BM25 分數），只用於同一次回答內排序。

錯誤情境：問題為空或超過 500 字 → 400；帶了無效的 `Authorization` → 401；Ollama 無法連線或逾時 → 503；切換為 Claude 但尚未實作 → 501。

### 切換為 Claude API

修改 `backend/src/main/resources/application.yml`（或設定環境變數）：

```yaml
llm:
  provider: claude   # 或設定環境變數 LLM_PROVIDER=claude
```

並設定環境變數 `ANTHROPIC_API_KEY`。目前 `ClaudeLlmClient` 僅為框架 stub（尚未實作實際呼叫），呼叫客服 API 會回傳 501，待後續階段補上實作。

**尚未涵蓋（目前不計畫實作）**：`ClaudeLlmClient` 的實際呼叫實作、多輪對話記憶、串流回應（SSE）、速率限制、token 用量監控。

---

## 題目需求對應

- 使用 Vue.js：已完成
- 使用 Spring Boot：已完成
- RESTful API：已完成
- 使用 Maven：已完成
- Stored Procedure：已完成
- Transaction：已完成
- DDL / DML 放 DB 資料夾：已完成
- SQL Injection 防護：已完成
- XSS 防護：已完成
