# 059 — Phase 3.3 #18 B3 VM 準備提示詞

給下一個 session（或現在這個 session 直接接續）用的提示詞。目標：把「VM 一旦到位就能立刻接上 B3」所需的東西先準備好。B3 本身（GitHub Actions deploy job／GitHub Environment 核准／部署腳本）**不在本提示詞範圍**，那是 VM 就緒之後的下一步。

## 人機分工（先講清楚——有些事我做不到）

**只能使用者自己做**（建立帳號、花錢屬於安全規則明確禁止我代辦的事項）：
1. 挑一家雲端服務商，租一台 **Ubuntu 22.04 或 24.04 LTS** VM。因為決定維持自架 Ollama（見 `docs/tasks/057` §0），記憶體規格要抓比純 web 服務更高一級——實際數字建議先參考 B2 本機驗收時 `docker stats` 觀察到的 Ollama 常駐用量再決定，沒有量過的話至少抓 8GB 以上起跳比較保險。
2. 記下 VM 的公網 IP。
3. 把我準備好的部署用 SSH 公鑰貼進 VM（多數雲端商在建立當下就能貼公鑰；沒有的話事後用臨時密碼登入一次手動加進 `~/.ssh/authorized_keys`）。
4. 登入 DuckDNS 網頁，把 `whitehot0321.duckdns.org` 的 IP 改成這台 VM 的公網 IP（或用之前那組 update token 呼叫 DuckDNS 的更新 API——token 不要貼給我，你自己執行就好）。

**我現在就可以先準備好，等你有 VM 立刻能用**：
1. 生成一組**專用**的部署 SSH 金鑰對（不是你平常用的金鑰，只給這次部署用），私鑰留在本機、不進 repo。
2. 寫一份 VM 初始化腳本（`scripts/vm-bootstrap.sh`）：安裝 Docker Engine + Docker Compose plugin、建立一個非 root 的部署使用者、`ufw` 只開 22（SSH）／80／443、SSH 硬化（禁密碼登入、只認金鑰）、把這個 repo clone 到 VM 上的固定路徑。
3. 一份簡短的「VM 到手後照著做」清單：貼公鑰 → 跑 bootstrap 腳本 → 更新 DuckDNS → 驗證 SSH/Docker/防火牆都正常。

## 交付物

- `deploy_key` / `deploy_key.pub`（SSH 金鑰對，私鑰只存在本機，不 commit）
- `scripts/vm-bootstrap.sh`
- 更新本文件的「執行結果」章節，記錄金鑰指紋（不是私鑰內容）與腳本涵蓋的項目

## 驗收（VM 到位後才能跑，不是現在）

- `ssh -i deploy_key <deploy-user>@<VM_IP>` 能登入
- `docker --version`、`docker compose version` 正常
- `sudo ufw status` 只顯示 22/80/443 三個埠
- `ping whitehot0321.duckdns.org` 解析到 VM 的公網 IP
- repo 已 clone 在 VM 上，`.env.prod`（真實值，只在 VM 上填，不進 repo）已就位

## 明確不做（本提示詞範圍外）

- 不建立任何雲端帳號、不代刷卡、不登入使用者的雲端主控台
- 不建立 GitHub Environment 或其 secrets（屬 B3 主線）
- 不寫 GitHub Actions 的 `deploy` job（屬 B3 主線）
- 不把 DuckDNS token 或任何雲端服務密鑰寫進 repo/Notion/對話紀錄

## 下一步

VM 真的到位、上面章節驗收都過了之後，才展開 B3 本身：GitHub Actions `deploy` job＋GitHub Environment 人工核准＋部署前備份（沿用 `scripts/mysql-backup-restore` 的邏輯，Linux 版）＋health gate＋失敗自動回滾。

## 執行結果（2026-09-29，Claude Code）

「我現在就可以先準備好」的三項已完成：

1. **部署用 SSH 金鑰對**：`ssh-keygen -t ed25519` 產生於使用者本機 `~/.ssh/esun_shop_deploy`（私鑰，權限 600）／`~/.ssh/esun_shop_deploy.pub`（公鑰，權限 644）。私鑰只存在本機，未進 repo、未貼進本文件、未貼進任何對話。公鑰指紋：`SHA256:gVt6PtXdddN1e7DLgpvvjmKs12XV1DMfw6ulWUWpzq4`（公鑰內容不是機密，已直接寫入 `scripts/vm-bootstrap.sh` 供腳本自動安裝到 VM 上）。
2. **VM 初始化腳本**：`scripts/vm-bootstrap.sh`（`bash -n` 語法檢查通過；因為還沒有真實 VM，**未在真實主機上執行過**，僅靜態核對）。涵蓋：安裝 Docker Engine + Compose plugin（官方 apt repo）、建立非 root 的 `deploy` 使用者並裝好上面那把公鑰、`ufw` 只放行 22/80/443、SSH 硬化（`PasswordAuthentication no`、`PermitRootLogin no`）、把 repo clone 到 `/opt/esun-shopping`。每一步都先檢查是否已存在，可重複執行。
3. **VM 到手後的操作清單**：已內嵌在腳本執行完的輸出裡（驗證 SSH／Docker／ufw、更新 DuckDNS、在 VM 上自己建立 `.env.prod`、手動 smoke test）。

**尚未做、也不屬於這次範圍**：任何雲端帳號/VM 本身、GitHub Environment、B3 的 deploy job。`scripts/vm-bootstrap.sh` 因為只含公鑰（非機密）與不含真實網域外的任何值，可以安全提交進 repo；已請示使用者是否提交。

## 執行結果（本機 Hyper-V VM，2026-10-24）

**邊界重申：以下是本機 Hyper-V VM 的實測記錄，不是 B'（正式對外部署）完成，也不是「已部署到 VM」——沒有公網 IP、沒有 Let's Encrypt、GitHub Actions 連不進來、沒有 DuckDNS。**

### VM 規格
- Hyper-V Generation 2，4 vCPU，8GB 固定記憶體（非動態），40GB VHDX，網路接 Default Switch。
- Ubuntu 22.04.5 LTS Server（`ubuntu-22.04.5-live-server-amd64.iso`，來源 `releases.ubuntu.com`，下載後 SHA256 與官方 `SHA256SUMS` 核對一致）。

### 使用者與帳號
- `vmadmin`：管理/登入帳號，有 sudo 權限（已驗證）。
- `deploy`：由 `vm-bootstrap.sh` 自動建立，屬於 `docker` 群組，是部署金鑰登入的操作帳號。
- 安裝精靈預設建立的第一個帳號（hostname 當時也被帶成同一個名字）已確認多餘，在所有驗收通過後以 `deluser --remove-home` 移除。

### Host key 公開指紋（ED25519，私鑰未寫出）
```
SHA256:s2C+uDJOkYSbSJ6Nv8be6HnUZgBRolmDZT6uHUFSPJk
```
核對方式：VM 本機 `/etc/ssh/ssh_host_ed25519_key.pub` 讀出的內容，與從宿主對 VM IP 執行 `ssh-keyscan` 掃描到的公鑰逐字比對一致後，才寫入宿主端專用的 `known_hosts`（未用 `-k`、未用 `StrictHostKeyChecking=no`）。VM 重開機後 Default Switch 重新配發了 IP（DHCP 行為，預期中），對新 IP 重新掃描比對，公鑰內容與上述指紋相同，確認是同一台機器後才繼續連線。

### ufw / sshd 設定
- `ufw status verbose`（**本次 VM 的實際觀察值**）：`active`，`Default: deny (incoming), allow (outgoing), deny (routed)`，僅開放 `22/tcp`、`80/tcp`、`443/tcp`（含 IPv6），開機自動啟用（"enabled on system startup"）。
- **注意**：`scripts/vm-bootstrap.sh` 目前只執行 `ufw allow OpenSSH`／`ufw allow 80/tcp`／`ufw allow 443/tcp`／`ufw --force enable`，**沒有**顯式呼叫 `ufw default deny incoming`。上面觀察到的 `deny (incoming)` 是 Ubuntu `ufw` 套件本身的內建預設值，不是這份腳本明確保證的設定——腳本沒有強制重新套用這個 default policy，換一台 VM 或換一個 ufw 版本時，不保證一定會是這個結果。
- `/etc/ssh/sshd_config`：`PermitRootLogin no`、`PasswordAuthentication no`（由 `vm-bootstrap.sh` 設定，重開機後仍維持）。

### 兩次 digest 部署
- 第一次：commit `110afbc0bcba38778741fd641d84a0e7f512e1bf`，backend `sha256:351c91967d2c86702fe499b252cde7800fa08710be08d94c3644a90e8ca30c8e`，frontend `sha256:1c923342e305cab54f267fe3576ce89faf36e82b6f6ed9519c42c06eeb04c5b3`。
  - 第一次嘗試：health gate 以 `exit 12` 失敗（`backend=healthy`，但 `https://esun.internal/api/products/available` 回應碼 `000`），原因是 Caddy 內部自簽 CA 不受 VM 系統信任——**符合預期**。
  - 本機 workaround（不屬於正式流程）：從 `caddy-data` volume 取出 `/data/caddy/pki/authorities/local/root.crt`，用 `update-ca-certificates` 裝進 VM 系統信任區，重跑同一次部署。
  - 重跑結果：`health gate passed`，`https://esun.internal/api/products/available=200`，`deploy ok`。
- 第二次：commit `53df1a392ecf8fa97c2b44fcba5d2c9c34a20a2b`，backend `sha256:880d6f5376c54107e13ce1b9de4bb0e254aa14f44db6a3adc58a9727775b7815`，frontend `sha256:d3c98c77a4d909f2dffdc1da48950b2821e61008282d5be6ae68c1d7d57a42d2`。
  - 正常升級流程（非 first deploy），執行了加密備份（`scripts/mysql-backup.sh`，產出 `.sql.gz.enc`），`health gate passed`，`deploy ok`。
  - 本輪未做刻意失敗與 rollback 測試——這是本機可以演練、但本輪尚未執行的項目（見下方「本機可驗證但本輪未完成」）。

### 重開機驗收
- `sudo reboot` 後：`docker` systemd 服務 `active`/`enabled`；5 個 compose 服務（mysql/redis/ollama/backend/caddy，皆 `restart: unless-stopped`）自動恢復且回報健康；`https://esun.internal/api/products/available` 再次回應 `200`，不需重裝 CA 或任何人工介入。
- `sshd_config` 硬化設定、`ufw` 規則、hostname 在重開機後均維持不變。

### 本機無法驗證清單
- Let's Encrypt（真實憑證簽發）
- GitHub Actions 實際連線（本輪用 VM 內自行產生的測試用 Actions 金鑰，從 VM 內部對自己發起 loopback SSH 模擬 `restrict,command=` 的限制路徑，驗證了 `esun-deploy-entry` 的指令格式與拒絕邏輯，但不是真的從 GitHub Actions runner 連進來）
- 公網防火牆（僅驗證了 VM 內部 `ufw` 規則，未驗證雲端服務商層級的安全群組/外部防火牆）
- DuckDNS／正式 DNS 解析（`DOMAIN` 使用 `esun.internal`，未碰 DuckDNS，也沒有任何 A/AAAA 記錄可供解析）

### 本機可驗證但本輪未完成
以下兩項在本機（或下一輪本機 dry run）其實可以演練，但這一輪沒有執行，不要跟「只有真實 VM 才能做」混在一起：
- 未登入 GHCR、且清除／排除本機已 cache 的 image 之後，重新匿名 pull backend／frontend image，確認在完全沒有預先登入、沒有預先 cache 的環境下 `docker compose pull` 仍能成功。
- deliberate failing deploy 與自動 rollback 演練：故意讓某個 digest 或 health gate 失敗，驗證 `scripts/deploy-vm.sh` 真的會自動 rollback 到前一個已知良好版本，而不是只驗證「第一次部署失敗且無 rollback target 時退出 12」這條路徑。

### 仍須真實公網 VM／GitHub Actions 才能完成的清單
- 以上「本機無法驗證清單」全部項目，以及：
  - DuckDNS／正式 DNS 的 A/AAAA 記錄實際解析到這台 VM 的正確公網 IP。
  - 從外部 resolver／外部網路（非本機、非同一內網）確認 DNS 傳播結果，以及 80/443 對外可達性——本機內部能連到自己，不代表外部網路能連進來。
- 真實 GitHub Actions workflow 以 `DEPLOY_SSH_KEY`／`DEPLOY_HOST`／`DEPLOY_KNOWN_HOSTS` 這些正式 secrets 連線、觸發部署，並在失敗時觸發真正的自動 rollback（本輪的 loopback 模擬不算）。
- 真實網域下 Caddy 向 Let's Encrypt 自動取得「公開信任」的正式憑證（本輪因為 `DOMAIN=esun.internal` 且無公網，完全繞過了這段，health gate 能過是因為手動裝了 Caddy 的內部自簽 CA，不是真實、公開信任的憑證鏈）。

**重申**：以上兩節列出的項目都還沒有在真實公網 VM 上跑過，本輪結果不等於 B' 完成，也不等於正式對外服務已部署或已完成。VM 保留未刪除，供下一輪接續使用。
