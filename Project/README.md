# 电商营销内容创作平台

商家可以维护商品资料和已确认的商品事实，选择商品生成营销文案或商品图，在任务中心查看生成过程，再审核候选内容并归档素材。创作工作台还提供商品精修、抠图、参考样式和项目画板。

## 个人空间与组织

登录后默认进入个人空间，创作和发布知识无需审核。通过左上角空间选择器创建组织或输入邀请码加入团队。成员加入后可使用共享素材，所有者和管理员可在「组织管理」中分配部门及角色。发布登记只保存发布记录。

升级时按顺序执行 2026-12-16 的 01、02 两个迁移。运行 02 前请先核对历史资料的归属。参阅[空间权限、迁移和越权测试](docs/architecture/workspaces.md)。

## 项目结构

| 目录 | 职责 |
| --- | --- |
| [frontend](frontend/) | Vue 3、TypeScript 和 Element Plus 工作台。页面按业务划分在 `src/features/` 下。 |
| [backend/business-api](backend/business-api/) | Spring Boot 业务 API。处理身份认证、商品、活动、生成任务、审核和素材存储。 |
| [backend/ai-orchestrator](backend/ai-orchestrator/) | FastAPI 服务。运行 LangGraph 工作流，调用文本和图像模型，返回生成结果及执行记录。 |
| [database](database/) | MySQL 基础表、增量迁移及可选的演示数据。 |
| [docs](docs/README.md) | 架构、接口、工作流和开发文档索引。 |

开发时，浏览器通过 Vite 的 `/api` 代理访问业务 API（默认端口 8080）。业务 API 读写 MySQL，并通过内部令牌调用 AI 服务（默认端口 8000）。模型密钥只需配置在 AI 服务端。

## 本地启动

准备 MySQL 8、JDK 21、Maven、Python 3.11 或更高版本，以及 Node.js 22 和 npm。以下 PowerShell 示例均从仓库根目录开始，三个服务各使用一个终端。

### 1. 初始化数据库

在 MySQL 客户端执行以下语句创建开发库，再执行 [schema.sql](database/schema.sql)。随后按文件名升序执行 [migrations](database/migrations/) 中的 SQL，补齐账户、审核、素材和商品图等表及字段。已有数据库只执行尚未应用的迁移。

```sql
CREATE DATABASE IF NOT EXISTS marketing_content_platform CHARACTER SET utf8mb4;
```

如需体验文案生成，建好账号后可导入[演示商品](database/seeds/demo_products.sql)并执行[演示数据归属脚本](database/seeds/assign_demo_workspace.sql)，也可登录后在管理页面创建品牌和商品。

### 2. 启动 AI 编排服务

在本机配置 `AI_INTERNAL_TOKEN`。生成文案需要 `DEEPSEEK_API_KEY` 和 `OPENAI_MODEL`，生成商品图需要 `DASHSCOPE_API_KEY` 和工作空间对应的 `DASHSCOPE_BASE_URL`。环境变量也可写入 AI 服务目录的私有 `.env`，请勿提交该文件。完整参数见 [AI 服务说明](backend/ai-orchestrator/README.md)。

```powershell
cd Project/backend/ai-orchestrator
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe -m app
```

### 站内消息

已有数据库先执行 [消息表迁移](database/migrations/2026-12-15-notifications.sql)，再重启业务 API。新建库的 schema.sql 已包含三张消息表。只有新提交的任务会登记发起人，不根据历史商品推断任务归属。

- 登录后，顶部铃铛每 5 秒查询站内消息。点击消息可查看关联内容，设置中可分别关闭 21 类提醒。
- 生成结果按任务批次通知提交者。工作流由画布在执行结束时上报汇总，关闭页面可能导致汇总缺失。团队文案待审消息发给有审核权的其他成员，审核结果发给任务创建者。
- 团队知识待审提醒发给有审核权的其他成员。审核结果和发布提醒发给作者。未确认商品资料提醒发给执行操作的账号。
- 营销活动只通知当前空间内有权查看活动的账号。草稿或已启用活动开始前 24 小时、已启用活动结束前 24 小时分别提醒一次。
- AI 服务每 30 秒检查一次，连续两次不可用时通知管理员。生成时遇到服务异常也会通知发起人。

### 3. 启动业务 API

在业务服务的终端配置 `DB_USERNAME`、`DB_PASSWORD` 以及与 AI 服务相同的 `AI_INTERNAL_TOKEN`。默认数据库位于本机 3306 端口，其他地址通过 `DB_URL` 指定。首次登录可在用户表为空时设置 `AUTH_BOOTSTRAP_ACCOUNT` 和 `AUTH_BOOTSTRAP_PASSWORD`，并在接受条款后设置 `AUTH_BOOTSTRAP_TERMS_ACCEPTED=true`。

以下两个认证开关仅用于本机 HTTP 调试。HTTPS 部署保留默认值。

```powershell
cd Project/backend/business-api
$env:AUTH_REQUIRE_HTTPS = "false"
$env:AUTH_SECURE_COOKIE = "false"
mvn spring-boot:run
```

### 4. 启动前端并体验工作流

```powershell
cd Project/frontend
npm ci
npm run dev
```

打开 Vite 输出的 Local 地址并登录。选择或新建商品，确认商品事实，在工作台提交生成任务。进入任务中心查看执行节点和候选结果。个人空间可以直接登记发布，团队空间由其他有审核权限的成员在「审核与发布」中处理。若修改了业务 API 端口，请同步调整 [Vite 开发代理](frontend/vite.config.ts)。

## 开发验证

| 检查项 | 执行位置与命令 |
| --- | --- |
| 前端类型检查和生产构建 | 在 `frontend/` 执行 `npm run build`。 |
| Java 测试 | 在 `backend/business-api/` 执行 `mvn test`。 |
| Python 测试 | 在 `backend/ai-orchestrator/` 执行 `.\.venv\Scripts\python.exe -m unittest discover -s tests`。 |
| AI 服务存活检查 | 服务启动后执行 `Invoke-RestMethod http://127.0.0.1:8000/health`。模型凭据需通过对应生成任务验证。 |

## 延伸阅读

- [账户认证与本地 HTTP 配置](docs/api/authentication.md)
- [生成任务 API](docs/api/generation-workbench.md) · [品类文案工作流](docs/workflows/category-copy.md)
- [审核接口](docs/api/reviews.md) · [素材接口](docs/api/materials.md)
- [前端原型说明](docs/development/frontend-prototype.md) · [前端设计规范](../Document/前端设计规范文档.md)
