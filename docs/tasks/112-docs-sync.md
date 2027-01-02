# 112 — 文件與現況同步

日期：2027-01-02（Asia/Taipei）。基準：`advanced-v2` @ `3bcfafd`。風險 Low（文件，加上刪除沒有人引用的前端檔案與樣式）。

| 項目 | 結果 |
|---|---|
| `docs/architecture.svg` | `Spring Boot 3.x` 改成 `4.x`；測試數字改成「JUnit · Testcontainers · Vitest」，不再需要跟著更新。已在瀏覽器確認畫面 |
| `docs/tasks/098` 步驟 0 | 移除「架構圖有兩處過時」的提醒 |
| `CLAUDE.md` | Phase 1 改成完成；Phase 2 候選逐項對照程式碼，只剩樂觀／悲觀鎖比較與 DDD 實驗沒做；agent 表補上 `test-engineer`。工作規則沒有改 |
| `docs/project-state.md` | 補記 PR #74、#75 與 `tomcat.version` 覆寫的移除條件；把「監控未整合」「M4 儀表板未實作」等舊敘述標成已被取代 |
| `frontend/src/components/ProductForm.vue` | 沒有任何引用（上架功能在 `ProductManagement.vue`），已刪除；連同只有它使用的 `.product-form summary`、`__grid`、`__actions` 樣式。`ProductReviews.vue` 仍用 `class="product-form"`，但它是 `<form>`，那些樣式本來就不會套用 |

## 驗證

- 後端 `mvn -B clean test`（`3bcfafd`）：485 個測試，0 失敗，1 略過（需要本機 Ollama 的檢索評估），JaCoCo 門檻通過。
- 前端 `npm test`：`node:test` 3 個、Vitest 138 個全過；`npm run build` 成功。
