# 113 — Spring Boot 4.1.3 → 4.1.4，移除 Tomcat 覆寫

日期：2027-01-02（Asia/Taipei）。基準：`advanced-v2` @ `3bcfafd`。風險 Medium（全部後端執行期相依的修補版升級，沒有改程式碼）。

- `backend/pom.xml`：parent 改成 4.1.4，刪除 `tomcat.version` 11.0.30 的覆寫（`c4c0101`，2026-12-23，CVE-2026-118028）。
- 4.1.4 已在 Maven Central。`mvn dependency:list` 確認它自己管理的版本：Tomcat **11.0.30**（和覆寫的版本相同）、Spring Framework 7.0.12、Jackson 3.1.9、Spring Data Redis 4.1.4。
- 4.2.x 也已發布，但那是次版本升級（`088` 記錄了 `server.tomcat.*` 屬性等變更），不在這次範圍。

## 驗證

- 後端完整測試：485 個，0 失敗，1 略過，和升級前的基準相同。分成 4 份平行跑，之後補跑 3 個分片時漏掉的類別（4 個測試）。JaCoCo 門檻不適用於分片，由 PR 的 CI 檢查。
- Trivy：由 PR 的 CI（`docker-build` 掃描建好的後端映像，包含內嵌 Tomcat）檢查；這就是當初加上覆寫的原因，所以它通過才代表覆寫可以移除。
