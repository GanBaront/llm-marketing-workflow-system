# 素材管理

素材文件默认存放在业务 API 工作目录下的 `storage/materials`，可用环境变量 `APP_STORAGE_DIR` 指定持久化目录。该目录应加入 `.gitignore` 并纳入部署环境备份，不要提交素材文件到 Git。服务进程需具备该目录读写权限。

## 接口

- `GET /api/v1/materials?keyword=&status=ACTIVE&page=1&pageSize=20`：分页检索，状态支持 `ACTIVE`、`INACTIVE`、`ALL`。
- `POST /api/v1/materials`：multipart/form-data，字段 `file`、`name`，可选 `productId`、`campaignId`、`tags`（JSON 数组）。仅支持 JPG、PNG、WebP、GIF，单文件最大 10 MB。
- `GET /api/v1/materials/{assetId}/file`：读取图片预览。
- `PUT /api/v1/materials/{assetId}`：更新名称、标签、商品/活動關联和状态。

素材记录采用停用保留，不物理删除，避免数据库关联和文件清理不一致。

数据库需先执行 `database/migrations/2026-11-09-marketing-assets.sql`。
