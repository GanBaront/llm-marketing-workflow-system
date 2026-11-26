# AI 内容生成工作台接口契约

前端只调用 Spring Boot 业务 API；业务 API 负责商品、品牌和活动数据校验，并协调 AI 编排服务。业务 API 使用 MySQL 持久化商品、营销活动、生成任务、候选结果、质量检查和后端工作流节点记录；基础建表脚本见 Project/database/schema.sql。已有数据库按日期应用生成、活动和类别工作流增量迁移。类别工作流新增的快照列见 [迁移脚本](../../database/migrations/2026-11-26-category-workflow-trace.sql)。数据库凭据通过 DB_URL、DB_USERNAME、DB_PASSWORD 环境变量提供，不写入源码。文案由独立 FastAPI + LangGraph 工作流生成，模型采用 OpenAI 兼容接口，模型凭据只配置在 AI 服务环境变量。演示商品带有 demo: DEMO 标记，不得作为正式业务数据使用。

## 查询可用商品

`GET /api/v1/products?status=active&page=1&pageSize=20`

登录用户可查询共享工作区中状态为 ACTIVE 的商品。页码从 1 开始，pageSize 范围为 1 至 100。

```json
{
  "items": [
    { "id": "prd_123", "name": "晨光森林·冷萃乌龙茶", "brandName": "晨光森林", "imageUrl": null, "demo": "DEMO" }
  ],
  "page": 1,
  "pageSize": 20,
  "total": 1
}
```

## 商品与品牌资料维护

商品与品牌管理页面使用登录会话维护团队共享资料。

- `GET /api/v1/brands?keyword=&status=ALL&page=1&pageSize=100`：分页查询品牌；`status` 支持 `ALL | ACTIVE | INACTIVE`。
- `POST /api/v1/brands`、`PUT /api/v1/brands/{brandId}`：创建或完整更新品牌，字段为 `name`、`description`、`positioning`、`tone`、`visualGuidelines`、`status`。
- `GET /api/v1/management/products?keyword=&brandId=&status=ALL&page=1&pageSize=20`：分页查询全部状态商品，并返回品牌、演示标记和已确认事实数量。
- `POST /api/v1/management/products`、`PUT /api/v1/management/products/{productId}`：创建或完整更新商品，字段为 `name`、`brandId`、`category`、`imageUrl`、`status`、`demo`。
- `GET /api/v1/products/{productId}/facts`：查询商品事实及其来源和确认状态。
- `POST /api/v1/products/{productId}/facts`：新增事实，字段为 `name`、`value`、`sourceType`、`sourceNote`。省略 `sourceType` 时按 `USER_CONFIRMED` 处理；`USER_CONFIRMED` 会确认，`IMAGE_OBSERVED` 和 `AI_INFERRED` 始终未确认。
- `PATCH /api/v1/product-facts/{factId}/confirmation`：请求体 `{ "confirmed": true }`，只允许确认或撤销 `USER_CONFIRMED` 事实。

商品与品牌状态为 `ACTIVE | INACTIVE`。确认事实的查询/生成边界不变：只有 `source_type = USER_CONFIRMED` 且 `is_confirmed = 1` 的事实会进入文案工作流。

## 营销活动

- `GET /api/v1/campaigns?keyword=&productId=&status=ALL&page=1&pageSize=20`：分页查询活动，可按活动/商品名称、商品和状态筛选。
- `GET /api/v1/campaigns/{campaignId}`：查询活动详情。
- `POST /api/v1/campaigns`、`PUT /api/v1/campaigns/{campaignId}`：创建或完整更新活动。字段为 `name`、`productId`、`objective`、`targetAudience`、`channels`、`theme`、`copyTone`、`requirements`、`status`、`startAt`、`endAt`。
- `status` 为 `DRAFT | ACTIVE | COMPLETED | ARCHIVED`；不提供物理删除。活动必须关联启用商品；开始/结束时间可不填，结束时间不得早于开始时间。已有生成任务关联活动后，不允许更换该活动的商品。
- 活动维护和查询沿用团队共享工作区的登录会话。

## 创建生成任务

`POST /api/v1/generation-tasks`

```json
{
  "productId": "prd_123",
  "campaignId": "cmp_optional",
  "mode": "TEXT_ONLY",
  "copyTone": "FRESH_NATURAL",
  "imageRatio": "PORTRAIT_3_4",
  "requirements": "突出冷萃工艺与清爽口感，适合夏日社交媒体传播"
}
```

字段约束：`productId` 必填；`campaignId` 可选，非空时活动必须存在、状态为 `DRAFT` 或 `ACTIVE`，且关联同一商品；`mode` 保留 `TEXT_ONLY | IMAGE_ONLY | TEXT_AND_IMAGE` 枚举，但当前仅接受 `TEXT_ONLY`；其他模式返回 `400 FEATURE_NOT_AVAILABLE`，不会创建任务。`copyTone` 为 `FRESH_NATURAL | PLAYFUL | PROFESSIONAL | WARM`；`imageRatio` 为 `SQUARE_1_1 | PORTRAIT_3_4 | LANDSCAPE_16_9`（文案模式忽略）；`requirements` 可选，最多 200 字。

关联活动时，Spring Boot 将活动目标、客群、渠道和主题随商品资料传入 FastAPI。LangGraph 将其作为创作方向，不能将活动资料当作商品事实；商品事实仍只来自已确认事实集合。未关联活动的请求保持原有行为。

返回 `202 Accepted`。任务先以 `QUEUED` 创建，业务 API 使用有界后台执行器处理，并更新为 `PROCESSING` 后到达终态：

```json
{ "taskId": "gen_456", "status": "QUEUED", "createdAt": "2026-11-04T10:00:00+08:00" }
```

当队列容量耗尽时返回 `503 SERVICE_UNAVAILABLE`。FastAPI 未配置内部令牌时服务拒绝请求；模型未配置或调用失败时任务进入 `FAILED` 并返回稳定错误码和安全消息。

## 查询任务状态和结果

### 任务中心分页列表

`GET /api/v1/generation-tasks?status=ALL&productId=&keyword=&page=1&pageSize=20`

只读分页查询任务摘要。`status` 支持 `ALL | QUEUED | PROCESSING | SUCCEEDED | FAILED | CANCELLED`；`productId` 可选；`keyword` 同时匹配任务编号和商品名称；`page` 从 1 开始，`pageSize` 为 1 至 100。返回 `items`、`page`、`pageSize`、`total`；每条任务摘要包含 `taskId`、`productId`、`productName`、`productDemo`、`campaignId`、`campaignName`、`mode`、`status`、`progress`、`stage`、`errorCode`、`createdAt` 和 `updatedAt`。任务中心详情继续使用下述详情接口，不重复返回候选文案。

列表展示当前团队共享工作区的任务。

`GET /api/v1/generation-tasks/{taskId}`

返回字段：`taskId`、`status`、`progress`、`stage`、`result`、`error`、`createdAt`、`updatedAt`，以及可空的 `workflowTrace`。状态统一使用 `QUEUED | PROCESSING | SUCCEEDED | FAILED | CANCELLED`。处理中响应包含 `progress`（0 到 100）和 `stage`；完成后 `result.candidates` 为候选内容（含 `id`、`copyTitle`、`copyBody`、`hashtags`、`imageUrl`），`result.qualityChecks` 为基础质量检查列表。检查包括已确认事实引用和基础风险词提示，不构成法律结论，也不能保证发现所有编造内容。失败时 `error` 包含 `errorCode` 和用户可读 `message`，不得包含密钥或堆栈。任务不存在返回 `404 RESOURCE_NOT_FOUND`。

业务接口直接返回资源 JSON；错误响应为 `{ "code": "...", "message": "...", "traceId": "..." }`。参数校验失败返回 `400 VALIDATION_FAILED`。商品不可用/不存在返回 `404 RESOURCE_NOT_FOUND`。分页参数无效返回 `400 INVALID_REQUEST`。未接入模式返回 `400 FEATURE_NOT_AVAILABLE`。目前没有统一的成功响应包装层。

### 类别工作流记录

新任务的 `workflowTrace.context.knowledgeSources` 记录实际送入提示词的类别指引，每项保存条目 ID、版本、分段序号及原文。历史快照可能缺少此字段。完整字段和选材顺序见[类别知识库](../workflows/category-knowledge.md)。

`workflowTrace.context` 保存运行时的类别 `category`、`templateVersion`、渠道 `channels`、选入的 `selectedFacts`（含 ID、字段名和原值）、`omittedFactCount`、文案实际声明且有效的 `citedFactIds`、`model` 参数及首轮 `rewriteReasons`。`workflowTrace.nodes` 按顺序返回 `nodeKey`、`status`、`durationMs`、`errorCode`。历史任务或尚未得到 AI 响应的任务可返回 `workflowTrace: null`。进入编排后，即使最终失败也可保留快照和已执行的节点。

## 前端交互约定

- 先创建任务，再按 `taskId` 轮询状态；推荐间隔为 1、2、3、5 秒，终态后停止。前端中断或离开页面不应将后端任务视作取消。
- 页面展示持久化任务状态和失败重试入口；演示数据通过商品的 demo 标记识别，不得混入正式业务数据。
- 前端不得保存模型供应商 API Key，也不直接请求 AI 编排服务。
- Spring Boot 通过 `AI_ORCHESTRATOR_URL` 调用 FastAPI；两端使用同一 `AI_INTERNAL_TOKEN`。FastAPI 的 `DEEPSEEK_API_KEY`、`OPENAI_MODEL`、可选 `OPENAI_BASE_URL` 和 `OPENAI_TIMEOUT_SECONDS` 只配置于 AI 服务。
- Spring Boot 启动时会把遗留的 `PROCESSING` 任务标记为 `FAILED / SERVICE_RESTARTED`；当前不使用持久消息队列，也不自动续跑。
- 工作流节点耗时、状态和稳定错误码保存到 `generation_node_executions`，任务详情按执行顺序读取节点的名称、状态、耗时和错误码。
- 本地前端 Vite 开发服务器将 `/api` 代理到 `http://localhost:8080`；生产环境应由部署配置提供反向代理或设置 `VITE_API_BASE_URL`。
- Spring Boot 通过服务端会话校验登录身份。
