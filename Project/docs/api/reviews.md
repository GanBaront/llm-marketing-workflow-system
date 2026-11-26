# 内容审核接口

所有接口位于 `/api/v1/reviews`。仅展示生成成功任务中的候选文案；未产生审核记录的候选默认为 `PENDING`。

## 候选列表

`GET /api/v1/reviews?status=PENDING&page=1&pageSize=20`

`status` 支持 `PENDING`、`APPROVED`、`REJECTED`、`ALL`。每项返回候选文案、商品、任务、审核状态、意见、审核账号 `reviewer` 和审核时间 `reviewedAt`。待审记录的后两项为空。

## 提交审核决定

`PUT /api/v1/reviews/{candidateId}`

```json
{"status":"APPROVED","comment":"文案内容已核对"}
```

`status` 接受 `APPROVED` 和 `REJECTED`。业务服务从登录会话读取用户 ID 并保存，查询时关联对应账号。历史记录按原来填写的值展示。再次审核会更新当前决定、操作者及时间。审核接口沿用团队共享工作区的访问范围。

部署前须执行 `database/migrations/2026-11-09-candidate-reviews.sql`。
