# 内容审核接口

所有接口位于 `/api/v1/reviews`。团队请求通过 `X-Workspace-Id` 指定组织。审核队列包含生成成功的候选文案和已启用的图片素材，未产生审核记录的内容默认为 `PENDING`。个人空间免审，可直接登记发布。

## 候选列表

`GET /api/v1/reviews?status=PENDING&page=1&pageSize=20`

`status` 支持 `PENDING`、`APPROVED`、`REJECTED`、`ALL`。每项返回候选文案、商品、任务、审核状态、意见、审核账号 `reviewer` 和审核时间 `reviewedAt`。待审记录的后两项为空。

## 提交审核决定

`PUT /api/v1/reviews/{candidateId}`

```json
{"status":"APPROVED","comment":"文案内容已核对"}
```

`status` 接受 `APPROVED` 和 `REJECTED`。服务端按当前组织、角色和部门范围校验权限，并从会话获取审核人。不得审核本人创作的内容。登记发布前可再次审核，登记后不能改审。仅有发布权限的成员只能查询 `APPROVED` 列表。

图片审核使用 `GET /api/v1/reviews/images` 和 `PUT /api/v1/reviews/images/{id}`，筛选条件和审核决定与文案一致。

## 登记发布

文案使用 `POST /api/v1/reviews/{id}/publish`，图片使用 `POST /api/v1/reviews/images/{id}/publish`。团队内容须先通过审核。系统记录发布人和时间，不向外部渠道发送内容。数据库升级步骤见[个人空间与组织协作](../architecture/workspaces.md)。
