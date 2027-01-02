# 114 — 端點 × 角色的權限矩陣測試

日期：2027-01-02（Asia/Taipei）。基準：`advanced-v2` @ `3bcfafd`。風險 Low（只新增測試，沒有改程式碼）。

舊的 RBAC 證據（Task 020 的 86/86）來自已刪除的 `codex/phase30-rbac` 分支，不能證明現在的程式碼。這次直接對現行 controller 驗證。

## 矩陣

`RbacMatrixIntegrationTest` 經過真正的 `JwtAuthFilter`、controller、service 與 MySQL，逐一用四種身分呼叫全部 **68 個端點**（272 次呼叫）：

| 類別 | 端點數 | 匿名 | BUYER | SELLER | ADMIN |
|---|---|---|---|---|---|
| 公開（註冊登入、商品、評論與推薦、客服、付款回呼） | 10 | 可 | 可 | 可 | 可 |
| 登入的會員，只碰自己的資料（購物車、地址、個人資料、自己的訂單與評論） | 26 | 401 | 可 | 可 | 可 |
| 賣家功能（`/api/admin/products*`、`/api/seller/*`、`/api/admin/orders*`） | 22 | 401 | 403 | 可 | 可 |
| 管理員功能（稽核、儀表板、會員、優惠券） | 10 | 401 | 403 | 403 | 可 |

- 每一列都指向不存在的資料，所以「可」代表通過角色檢查後拿到 service 自己的答案（200、400、404、409、503），測試比對確切的狀態碼。
- `matrixListsEveryEndpoint` 從 Spring 的路由表列出所有端點並與矩陣比對：**以後新增端點卻沒決定誰可以呼叫，測試會失敗**。
- 同角色之間的擁有權（A 賣家不能改 B 賣家的商品）由各功能的測試涵蓋，不在這裡。

## 結果

- 全部符合預期，**沒有發現缺少角色檢查的端點**。
- 突變驗證：拿掉 `ProductController.requireSellerRole`、把儀表板放寬給 SELLER、再多加一條路由，70 個測試中有 13 個失敗（包含路由比對）；還原後 70/70。

## 供 owner 參考（現行行為，沒有改）

- SELLER 與 ADMIN 也可以下單、用購物車。Task 020 曾建議限制為 BUYER，但現行程式沒有這樣做。
- `/api/admin/products*` 與 `/api/admin/orders*` 名稱是 admin，實際上 SELLER 也可以用（只看得到自己的資料）。
