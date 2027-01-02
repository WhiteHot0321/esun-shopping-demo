# 123 — AI 客服可以乾淨關閉（`LLM_PROVIDER=none`）

分級：Medium（新增一個公開的唯讀端點、改正式 compose 的預設；不動訂單、付款與權限判斷）。分支 `claude/123-support-off`，基於 `advanced-v2` @ `3bcfafd`，2027-01-02。

## Owner 決定（2027-01-02）
推翻 [057](057-phase33-18-b2-external-resources-checklist.md) 的「維持自架 Ollama」，分兩步：

1. 先關閉客服上線（本任務）。主機不需要模型的記憶體。
2. 之後對話改用 Claude Haiku 5.5，embedding 留在主機上用 `bge-m3`。每月花費上限 US$5。需要 owner 先建立帳號與 API key，另開任務。

## Problem
沒有辦法關閉客服：`LLM_PROVIDER=none` 缺少 `LlmClient`，後端無法啟動；正式 compose 把 provider 寫死為 `ollama`，改 `.env.prod` 沒有作用；只停掉 Ollama 則每題回 503，`OllamaUnavailable` 告警一直響，而且前端按鈕還在。

## Solution
- **後端：** `none` 對應 `DisabledLlmClient`。不建立索引，商品寫入不呼叫模型；下架商品仍會刪除舊的向量。
- **API：** 新增公開的 `GET /api/support/status`，只看設定，不探測模型。關閉時 `POST /api/support/ask` 回 404，不是 5xx，所以不會算進錯誤率告警。
- **前端：** 讀到 `enabled: true` 才顯示按鈕；讀取失敗視為沒有提供。
- **部署：** 正式 compose 預設 `none`，`ollama` 服務改成選用的 profile。`.env.prod` 只需要改 `LLM_PROVIDER` 一行，`COMPOSE_PROFILES=${LLM_PROVIDER}` 會跟著走；CI 檢查開與關兩種情況。

開發環境的預設仍是 `ollama`，沒有改變。

## Engineering Concept
「沒有提供這個功能」和「功能壞掉」要分開。前者是設定，應該回 4xx、不告警、不顯示入口；後者才是 503 加告警。混在一起時，故意關閉會看起來像長期故障，真正的故障反而被忽略。

## Test Result

| 檢查 | 結果 |
|---|---|
| 後端完整 `mvn test` | 88 個類別、489 個測試，0 失敗，1 略過（`advanced-v2` 的 CI 為 485，新增 4 個） |
| `SupportDisabledIntegrationTest`（MySQL、prod profile、索引開啟） | 3 個全過：狀態為關閉、提問回 404、readiness UP、沒有 Ollama 序列、上架與下架正常且不留向量 |
| 前端 Vitest 與 build | 141 個全過（新增 3 個），build 成功 |
| 隔離的正式 compose，預設關閉 | 沒有 Ollama 容器；後端 healthy；上架商品回 200；沒有 5xx；瀏覽器畫面沒有客服按鈕 |
| 同一環境改成 `ollama` 再改回 `none` | 容器會啟動、狀態變成開啟；改回後狀態關閉 |
| 閒置記憶體（單次讀數） | mysql 417、backend 309、caddy 11、redis 4 MiB，合計約 0.74 GB |
| Codex 審查 | 第 1 輪 FAIL，唯一的 P1（字串少一個引號）是誤判，位元組檢查後撤回；第 2 輪 PASS，沒有 P1／P2／P3 |

## Trade-offs
- **已在執行的正式 compose 環境（例如 tunnel）下次部署時，客服會變成關閉。** 要保留，就在 `.env.prod` 加上 `LLM_PROVIDER=ollama` 與 `COMPOSE_PROFILES=${LLM_PROVIDER}`。
- 關閉 profile 不會停掉已在執行的 Ollama 容器（已實測），要另外執行 `--profile ollama rm -sf ollama`。模型留在 volume。
- 狀態端點只反映設定。Ollama 臨時故障時按鈕仍在，回答 503，與以前相同。
- 狀態請求失敗時，按鈕要等重新整理頁面才會出現。

## 沒有涵蓋
- 沒有在真實主機上部署，也沒有跑 Prometheus；只確認沒有 `shop_llm_ollama_up` 序列，告警因此沒有資料可觸發。
- 展示堆疊 `docker-compose.demo.yml` 沒有修改，仍顯示按鈕並回 503。

## Next Step
本機容量量測（`app_load.py` 並行 1／8／32，與 2 小時 soak），再來是 Claude 對話的實作。
