# AI 内容生成工作台接口契约

前端只调用 Spring Boot 业务 API；业务 API 负责商品和品牌数据校验，并协调 AI 编排服务。业务 API 使用 MySQL 持久化商品、生成任务、候选结果、质量检查和后端工作流节点记录；基础建表脚本见 Project/database/schema.sql，已有数据库需手动应用 Project/database/migrations/2026-11-04-ai-copy-workflow.sql。数据库凭据通过 DB_URL、DB_USERNAME、DB_PASSWORD 环境变量提供，不写入源码。文案由独立 FastAPI + LangGraph 工作流生成，模型采用 OpenAI 兼容接口，模型凭据只配置在 AI 服务环境变量。演示商品带有 demo: DEMO 标记，不得作为正式业务数据使用。

## 查询可用商品

`GET /api/v1/products?status=active&page=1&pageSize=20`

查询当前用户有权使用的可用商品摘要。当前实现忽略用户权限过滤（鉴权尚未接入），只返回数据库中状态为 ACTIVE 的商品，支持 page 从 1 开始、pageSize 范围 1 至 100：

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

## 创建生成任务

`POST /api/v1/generation-tasks`

```json
{
  "productId": "prd_123",
  "mode": "TEXT_ONLY",
  "copyTone": "FRESH_NATURAL",
  "imageRatio": "PORTRAIT_3_4",
  "requirements": "突出冷萃工艺与清爽口感，适合夏日社交媒体传播"
}
```

字段约束：`productId` 必填；`mode` 保留 `TEXT_ONLY | IMAGE_ONLY | TEXT_AND_IMAGE` 枚举，但当前仅接受 `TEXT_ONLY`；其他模式返回 `400 FEATURE_NOT_AVAILABLE`，不会创建任务。`copyTone` 为 `FRESH_NATURAL | PLAYFUL | PROFESSIONAL | WARM`；`imageRatio` 为 `SQUARE_1_1 | PORTRAIT_3_4 | LANDSCAPE_16_9`（文案模式忽略）；`requirements` 可选，最多 200 字。

返回 `202 Accepted`。任务先以 `QUEUED` 创建，业务 API 使用有界后台执行器处理，并更新为 `PROCESSING` 后到达终态：

```json
{ "taskId": "gen_456", "status": "QUEUED", "createdAt": "2026-11-04T10:00:00+08:00" }
```

当队列容量耗尽时返回 `503 SERVICE_UNAVAILABLE`。FastAPI 未配置内部令牌时服务拒绝请求；模型未配置或调用失败时任务进入 `FAILED` 并返回稳定错误码和安全消息。

## 查询任务状态和结果

`GET /api/v1/generation-tasks/{taskId}`

返回字段：`taskId`、`status`、`progress`、`stage`、`result`、`error`、`createdAt`、`updatedAt`。状态统一使用 `QUEUED | PROCESSING | SUCCEEDED | FAILED | CANCELLED`。处理中响应包含 `progress`（0 到 100）和 `stage`；完成后 `result.candidates` 为候选内容（含 `id`、`copyTitle`、`copyBody`、`hashtags`、`imageUrl`），`result.qualityChecks` 为基础质量检查列表。检查包括已确认事实引用和基础风险词提示，不构成法律结论，也不能保证发现所有编造内容。失败时 `error` 包含 `errorCode` 和用户可读 `message`，不得包含密钥或堆栈。任务不存在返回 `404 RESOURCE_NOT_FOUND`。

业务接口直接返回资源 JSON；错误响应为 `{ "code": "...", "message": "...", "traceId": "..." }`。参数校验失败返回 `400 VALIDATION_FAILED`。商品不可用/不存在返回 `404 RESOURCE_NOT_FOUND`。分页参数无效返回 `400 INVALID_REQUEST`。未接入模式返回 `400 FEATURE_NOT_AVAILABLE`。目前没有统一的成功响应包装层。

## 前端交互约定

- 先创建任务，再按 `taskId` 轮询状态；推荐间隔为 1、2、3、5 秒，终态后停止。前端中断或离开页面不应将后端任务视作取消。
- 页面展示持久化任务状态和失败重试入口；演示数据通过商品的 demo 标记识别，不得混入正式业务数据。
- 前端不得保存模型供应商 API Key，也不直接请求 AI 编排服务。
- Spring Boot 通过 `AI_ORCHESTRATOR_URL` 调用 FastAPI；两端使用同一 `AI_INTERNAL_TOKEN`。FastAPI 的 `DEEPSEEK_API_KEY`、`OPENAI_MODEL`、可选 `OPENAI_BASE_URL` 和 `OPENAI_TIMEOUT_SECONDS` 只配置于 AI 服务。
- Spring Boot 启动时会把遗留的 `PROCESSING` 任务标记为 `FAILED / SERVICE_RESTARTED`；当前不使用持久消息队列，也不自动续跑。
- 工作流节点耗时、状态和稳定错误码保存到 `generation_node_executions`，不包含提示词、原始模型响应或密钥，也不扩展当前公开任务响应结构。
- 本地前端 Vite 开发服务器将 `/api` 代理到 `http://localhost:8080`；生产环境应由部署配置提供反向代理或设置 `VITE_API_BASE_URL`。
- 当前接口未启用鉴权；接入登录后须由 Spring Boot 验证 Token 和资源归属，不能信任前端权限控制。
