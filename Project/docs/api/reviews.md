# 内容审核接口

所有接口位于 `/api/v1/reviews`。仅展示生成成功任务中的候选文案；未产生审核记录的候选默认为 `PENDING`。

## 候选列表

`GET /api/v1/reviews?status=PENDING&page=1&pageSize=20`

`status` 支持 `PENDING`、`APPROVED`、`REJECTED`、`ALL`。响应含 `items`、分页信息；每项包含候选文案、商品、任务、审核状态及意见。

## 提交审核决定

`PUT /api/v1/reviews/{candidateId}`

```json
{"status":"APPROVED","comment":"文案内容已核对","reviewer":"Gan"}
```

`status` 仅支持 `APPROVED` 和 `REJECTED`。驳回时建议填写具体原因；决定可再次提交以修订审核结论。当前项目尚未接入登录鉴权，`reviewer` 由调用方提供，不可视为可信身份凭据。

部署前须执行 `database/migrations/2026-11-09-candidate-reviews.sql`。
