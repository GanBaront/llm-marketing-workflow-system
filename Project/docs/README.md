# 项目文档

项目相关文档集中从这里查找。仓库级前端设计规范保留在 `Document/`，本页链接到权威文件，避免重复维护。

## 文档分类

### 架构

- [个人空间与组织协作](architecture/workspaces.md)包含角色分工、邀请码、审核与发布、旧数据迁移和越权测试。

- `architecture/`：系统边界、服务职责和关键技术决策。

### 数据库

- [核心业务表结构](../database/schema.sql)：品牌、商品事实、生成任务及结果表。
- [文案工作流增量迁移](../database/migrations/2026-11-04-ai-copy-workflow.sql)：已有数据库应用候选元数据列和节点执行表。
- [营销活动增量迁移](../database/migrations/2026-11-05-marketing-campaigns.sql)：新增活动表并将活动关联到生成任务。
- [本地演示商品（可选）](../database/seeds/demo_products.sql)：仅用于验证工作台流程，记录均标记为演示数据。

### API

- [AI 内容生成工作台接口草案](api/generation-workbench.md)：首个端到端流程的商品查询、创建生成任务和查询任务结果约定。
- [内容审核接口](api/reviews.md)：查看候选文案及提交通过/驳回决定。
- [素材管理接口](api/materials.md)：上传、检索、预览和关联营销素材。
- [认证与账户安全](api/authentication.md)：验证码、账号注册/登录、会话和部署安全配置。

### 工作流

- [类别知识库与中期演示](workflows/category-knowledge.md)包含成员职责、版本规则、生成选材和本机任务记录。
- [类别文案工作流与中期演示](workflows/category-copy.md)包含两类商品的资料规则、运行记录和复演步骤。

- `workflows/`：AI 生成、质量检查、审核等业务工作流设计。
- [FastAPI AI 编排服务](../backend/ai-orchestrator/README.md)：环境配置、本地启动和测试。

### 开发指南

- [AI 内容生成下一阶段计划](development/ai-content-generation-plan.md)列出商品详情图、图文协同与对照实验的交付顺序和验收条件。
- [前端设计规范](../../Document/前端设计规范文档.md)：布局、视觉、交互、技术栈和前后端交互约束。
- [AI 生成工作台原型说明](development/frontend-prototype.md)：当前原型位置、运行方式和已知边界。

## 建议阅读顺序

1. 先阅读前端设计规范，了解 UI 和技术约束。
2. 阅读生成工作台接口草案，对齐首个前后端流程。
3. 查看原型说明，配置 MySQL 环境变量后启动业务 API，再运行前端验证端到端流程。
