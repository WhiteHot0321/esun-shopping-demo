# 117 — CI、監控與部署的小型強化

日期：2027-01-02（Asia/Taipei）。基準：`advanced-v2` @ `3bcfafd`。風險 Medium。

`082` 的 L3、L5 與 `vm-bootstrap.sh` 的 Docker／ufw 檢查由 PR #79（task 120）處理，這裡不重複。

| 項目 | 做法 |
|---|---|
| `082` L6：第三方 action 用浮動 tag | `ci.yml` 的 8 種 action 全部固定到 commit SHA，註解保留版本；版本和原本的 tag 當時指到的相同 |
| CI 沒跑監控設定測試 | `config-validate` 加跑 `scripts/test/monitoring-config.test.sh`（告警規則單元測試、Alertmanager 設定、告警 overlay 缺檔時拒絕啟動） |
| k6 只能在本機跑 | 新增 `load-test.yml`，只能手動啟動，不擋 PR。k6 固定版本並核對 SHA-256。通過與否看正確性（不超賣、額度準確、零死鎖），延遲只供參考 |
| `run-phase3-suite.py` 依賴呼叫者 shell 裡的 `JWT_SECRET` | 每次執行自己產生，所以在乾淨的環境也能啟動後端 |
| Grafana 看不到 Ollama 狀態 | 新增 Ollama UP/DOWN 面板（`shop_llm_ollama_up`） |
| Grafana p95/p99 包含 `/api/support`，和告警不一致（Codex 審查 #19 的 P2） | 兩個查詢改用和 `HighP95Latency` 相同的過濾條件，標題註明 |
| MySQL root 密碼是弱密碼也能部署（Codex 審查 #18 的 P2） | `deploy-vm.sh` 部署前檢查 `DB_PASSWORD`，空白、常見預設值或佔位字串就拒絕，不印出內容；rollback 不受影響。後端刻意拿不到 root 密碼，所以只能在這裡檢查 |
| `deploy-vm.test.sh` 偶爾失敗 | 見下 |

## 偶發的 CI 失敗

PR #77 只改前端測試，`deploy-script-test` 卻失敗。在 GitHub runner 上重複執行約 1,500 輪後重現 1 次。原因是測試把健康檢查逾時設成 1 秒，而 bash 的 `SECONDS` 只有整秒：剛好跨秒時迴圈一次都不執行，健康的版本就被判失敗並回滾。測試改成 2 秒；準備步驟失敗時也會印出原因。正式環境的逾時是 180／300 秒，不受影響。

## 驗證

- `deploy-vm.test.sh` 在 WSL Ubuntu 全過；同一份測試對舊腳本執行時，6 個弱密碼案例失敗。
- shellcheck 通過（只剩 `/etc/os-release` 不存在於 shellcheck 容器的資訊提示）。
- `monitoring-config.test.sh` 13/13。
- `load-test.yml`：手動觸發只在檔案進入預設分支後才能用，所以先在本分支暫時加上 push 觸發，四個 workload 全部通過（2 分 21 秒），之後移除。
- Grafana 11.3 載入儀表板，確認新面板顯示 UP、標題沒有被截斷。
