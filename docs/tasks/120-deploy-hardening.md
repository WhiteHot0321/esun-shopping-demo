# 120 — 部署管線強化：migration 先行、SSH 強化真的生效、等核准不再卡住 CI

日期：2027-01-02（Asia/Taipei）。實作：Claude Code。分支 `feature/120-deploy-hardening`，基準 `advanced-v2` @ `3bcfafd`。
風險：**Critical**（部署、回滾）。審查者：Codex。來源：`082` 的 M1、M2、M4、L3、L5。Owner 於 2027-01-02 同意階段 0（修正）與階段 1（本機 VM 演練）。

## Problem 與 Solution

| # | 問題 | 修正 |
|---|---|---|
| M1 | migration 在 `up` 裡失敗時，Compose 已經停掉舊 backend；失敗紀錄又會擋住之後每一次含有它的部署，所以每次都中斷一次 | `deploy-vm.sh` 在備份之後、`up` 之前單獨執行 `run --rm --no-deps migrate`，舊版此時仍在服務。失敗就以 **exit 13** 停止，不更換任何容器。首次部署沒有資料庫，仍由 `up` 執行 |
| M2 | bootstrap 改的是 `sshd_config`，但 sshd 採用**最先**讀到的值，雲端映像的 `50-cloud-init.conf` 會先生效 | 改寫 `sshd_config.d/00-esun-hardening.conf`，先 `sshd -t`，再用 `sshd -T` 檢查實際生效值，不符就失敗 |
| M4 | 等待核准的 `deploy` 佔住 CI 的 concurrency group | `deploy` 只接受手動觸發（`workflow_dispatch`），而且 concurrency group 加上事件名稱，手動執行不會擋住 push 的 CI |
| L3 | forced command 的 regex 使用用戶端指定的 locale | `esun-deploy-entry` 開頭固定 `LC_ALL=C` |
| L5 | gate 通過但狀態檔寫不進去時 exit 1，被回報成「什麼都沒啟動」 | 改為 **exit 14**：「新版已上線，但沒有記錄」 |

另外兩個小修正：`vm-bootstrap.sh` 明確設定 `ufw default deny incoming`（以前靠套件預設值）；找到 `docker` 指令但 daemon 不回應時直接失敗，不再默默跳過安裝（WSL 實測踩過，見 `075`）。

Flyway 的輸出可能引用資料列內容（例如 `Duplicate entry '…'`），而 Actions log 是公開的，所以只寫到主機的 `/var/lib/esun-deploy/migrate.log`（600）。

## M4 是由歷史紀錄證實的

- run 39803876149（`53df1a3`）的 `deploy` 從 2026-10-22 15:26:40Z 等核准，到 2026-11-16 14:55:19Z 才被拒絕。
- 這 25 天內 push 到 `advanced-v2` 的 13 個 run 全部 `cancelled`，每個都是 0 個 job。
- 下一個 run 43890018820 在拒絕後 1 秒才建立 job。

## Repair after a failed migration（exit 13 之後怎麼做）

網站此時仍由舊版服務。MySQL 的 DDL 不會回滾，所以順序很重要：

1. 在 VM 上看 `/var/lib/esun-deploy/migrate.log`，找出失敗的版本與敘述。
2. 比對該 migration 檔，確認失敗之前有哪些敘述**已經生效**，手動還原它們（或之後的修正版要能容忍它們）。
3. 在 `/opt/esun-shopping` 清掉失敗紀錄：
   ```
   docker compose -p esun -f docker-compose.prod.yml --env-file .env.prod run --rm --no-deps migrate repair
   ```
4. 修正 migration、合併，再部署一次。

不自動執行 `repair`：它只清紀錄，會掩蓋只套用一半的 DDL。

第 3 步在已還原的舊 checkout 執行是安全的。用 MySQL 8.0 與 `flyway:11-alpine` 實測（V1、V2 已上線，V3 成功、V4 失敗）：從舊 checkout（只有 V1、V2）repair 只刪除失敗的 V4，V3 的成功紀錄仍在，之後修正版 V4 正常套用。

## Trade-offs

- 舊程式會短暫面對新 schema，所以 migration 只能做新增式變更。自動回滾原本就有同樣的前提。
- 成功的部署仍有停機（單一 VM），但不再包含 migration 的時間。
- 合併到 `advanced-v2` 不再自動排出待核准的部署，要自己到 Actions 手動觸發。
- 改到部署腳本本身的那次部署，仍由 VM 上**舊的** `deploy-vm.sh` 執行，新邏輯從下一次部署起生效；`esun-deploy-entry` 要重跑 bootstrap 才會更新。
- 兩個手動執行之間仍會互相等待：要先核准或拒絕前一個。

## Test Result

階段 0（2027-01-02）：

| 檢查 | 結果 |
|---|---|
| stub 測試，新腳本（WSL Ubuntu） | 144 通過、0 失敗 |
| 同一套測試跑舊的 `deploy-vm.sh` | 125 通過、**15 失敗**（都在 M1、L5 的案例；第一版 140 項時量測） |
| M2，Ubuntu 22.04 與 24.04 容器、真的 `sshd -T`、放入 `50-cloud-init.conf`（`PasswordAuthentication yes`） | 舊片段跑完仍是 `passwordauthentication yes`；新片段為 `no`，重跑結果相同 |
| M2 的失敗路徑 | 有更早的 drop-in 時 exit 1；設定無效時 exit 1 並移除自己的檔案。`systemctl` 是 stub |
| `repair` 從舊 checkout 執行 | 安全，見上一節 |
| actionlint；shellcheck | 無新 finding（shellcheck 容器沒有 `/etc/os-release`，只有既有那行的 SC1091 提示） |
| 後端、前端測試 | 沒跑，程式碼未動 |

### 獨立審查（Codex）

第 1 輪 FAIL：沒有 P1，一個 P2。exit 14 之後手動 `rollback` 會依舊紀錄退到 `PREVIOUS`，多退一版。修正：`rollback` 先比對執行中的 backend 映像，和紀錄不同就回到 `CURRENT`。新增 4 項測試，第一版腳本會失敗 5 項（含連帶影響）。兩個 P3 指出 stub 測試不能證明真實 Compose 與 sshd 的行為，由階段 1 的 VM 演練補上。

## 未驗證

- 真實雲端主機、Let's Encrypt、從 Actions 連入（階段 2 之後）。
- M4 的修正尚未在 GitHub 上以「等核准中再 push」實測，需要 owner 暫時設定 `DEPLOY_ENABLED=true`。
- L3 沒有對應的自動測試（測試環境只有 `C` 系列 locale）。

## 已知限制（不在本次範圍）

- bootstrap 之後 root 不能 SSH 登入，`deploy` 也沒有 sudo，管理只能走供應商主控台。階段 2 前要決定是否另建管理帳號。
- `deploy-vm.sh` 只使用 `docker-compose.prod.yml`，不含監控 overlay。
- 082 的 M3、M5、L1、L2、L4、L6 未處理。

## Engineering Concept

會失敗而且不能回滾的步驟，要放在還沒有動到服務中的版本之前。另外，「設定檔寫了什麼」不是證據，要問程式實際採用的值（`sshd -T`）。
