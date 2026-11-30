# 素材管理

素材文件默认存放在业务 API 工作目录下的 `storage/materials`，可用环境变量 `APP_STORAGE_DIR` 指定持久化目录。该目录应加入 `.gitignore` 并纳入部署环境备份，不要提交素材文件到 Git。服务进程需具备该目录读写权限。

## 接口

- `GET /api/v1/materials?keyword=&status=ACTIVE&productId=&page=1&pageSize=20` 支持按名称、状态和关联商品分页检索。状态可选 `ACTIVE`、`INACTIVE`、`ALL`。
- `POST /api/v1/materials`：multipart/form-data，字段 `file`、`name`，可选 `productId`、`campaignId`、`tags`（JSON 数组）。仅支持 JPG、PNG、WebP、GIF，单文件最大 10 MB。
- `GET /api/v1/materials/{assetId}/file`：读取图片预览。
- `PUT /api/v1/materials/{assetId}`：更新名称、标签、商品/活動關联和状态。

`DELETE /api/v1/materials/{assetId}` 可删除未引用的素材。图片任务使用的原图和已保存的成图受外键保护，删除会返回 `409`。可停用素材，历史任务仍可加载原文件。

先应用[素材表迁移](../../database/migrations/2026-11-09-marketing-assets.sql)，再应用[图片任务迁移](../../database/migrations/2026-11-28-product-images.sql)。以 `APP_STORAGE_DIR` 记录的位置备份文件，同时备份数据库中的素材关联。
