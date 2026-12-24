# 基于 LLM 与 LangGraph 的电商营销内容生成系统

商家可以在同一个工作台里维护商品资料、生成营销文案和商品图、审核候选内容，并把选中的作品归档到素材库。系统会记录每次文案生成使用的商品事实、质检结果和改写原因，方便回看某条卖点的依据。

[本地部署](Project/README.md) · [文案工作流](Project/docs/workflows/category-copy.md) · [团队权限](Project/docs/architecture/workspaces.md) · [接口与开发文档](Project/docs/README.md)

## 从商品资料到营销文案

以一款蓝牙耳机为例，先在商品资料里确认型号、兼容平台和续航，再选择投放渠道。生成详情页文案时，系统会优先选取规格和兼容信息。生成社交渠道文案时，会优先选取佩戴体验和使用场景等资料。

```mermaid
flowchart LR
    A[已确认的商品事实] --> B[按品类和渠道选取资料]
    B --> C[生成候选文案]
    C --> D{质量检查}
    D -->|通过| E[查看候选结果]
    D -->|需要修改| F[最多改写一次]
    F --> G[复检并记录结果]
```

生鲜商品重点核对产地、储存条件和计量单位，电子数码商品重点核对型号、接口、兼容平台和续航。其他品类使用通用模板。在任务中心可以查看各节点耗时和当次使用的资料快照。

## 图片创作与团队协作

- **图片创作**支持生成商品主图和详情图，也可以上传参考图，结合自有商品照片调整构图和风格。项目画板提供抠图和精修工具。
- **个人空间**可直接选用候选内容并登记发布。**团队空间**可按角色分配权限，由其他有审核权限的成员处理待审内容。
- **发布登记**只保存发布记录，不会自动将内容发布到外部电商平台。

## 系统架构

| 模块 | 技术栈 | 职责 |
| --- | --- | --- |
| [前端工作台](Project/frontend/) | Vue 3、TypeScript、Element Plus | 商品管理、创作画板、任务追踪与审核 |
| [业务 API](Project/backend/business-api/) | Java 21、Spring Boot | 身份认证、空间权限、任务管理与素材归档 |
| [AI 编排服务](Project/backend/ai-orchestrator/) | Python、FastAPI、LangGraph | 组织生成流程、调用模型、返回节点执行记录 |
| [数据库](Project/database/) | MySQL 8 | 保存业务数据和工作流记录，提供迁移脚本和演示数据 |

## 本地运行

准备 MySQL 8、JDK 21、Maven、Python 3.11+、Node.js 22 和 npm。首次运行请按[部署指南](Project/README.md)初始化数据库、安装依赖并配置环境变量。

两个后端服务需要配置相同的 `AI_INTERNAL_TOKEN`。数据库凭据配置在业务 API，模型密钥只配置在 [AI 编排服务](Project/backend/ai-orchestrator/README.md)。请勿提交本地 `.env` 文件。

完成首次配置后，从仓库根目录分别打开三个 PowerShell 终端运行以下命令。

| 服务 | 启动命令 |
| --- | --- |
| AI 编排服务 | `cd Project/backend/ai-orchestrator; .\.venv\Scripts\python.exe -m app` |
| 业务 API | `cd Project/backend/business-api; $env:AUTH_SECURE_COOKIE = "false"; mvn spring-boot:run` |
| 前端工作台 | `cd Project/frontend; npm run dev` |

上表的 Cookie 设置仅适用于本地 HTTP 调试。打开 Vite 输出的 Local 地址，前端会将 `/api` 请求转发到业务 API（默认端口 `8080`）。

可用 `Invoke-RestMethod http://127.0.0.1:8000/health` 检查 AI 服务是否在线。要验证模型配置，请登录后选择一个已确认商品事实的商品，提交文案生成任务，并在任务中心查看候选结果。
