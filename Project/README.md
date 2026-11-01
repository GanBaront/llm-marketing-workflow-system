# Project 项目入口

本目录采用前后端分离结构。前端 Vue 3 通过 HTTP API 调用业务后端；业务后端负责身份权限与业务数据，AI 编排服务负责模型能力和 LangGraph 工作流。项目按职责及业务模块组织，具体实现状态以各子目录内容为准。

## 文档导航

项目文档统一从 [`docs/README.md`](docs/README.md) 进入，按架构、API、工作流和开发指南分类。仓库级前端视觉与交互要求见 [`Document/前端设计规范文档.md`](../Document/前端设计规范文档.md)。

| 内容 | 入口 |
|---|---|
| 文档目录与阅读顺序 | [`docs/README.md`](docs/README.md) |
| 前端设计规范 | [`Document/前端设计规范文档.md`](../Document/前端设计规范文档.md) |
| AI 生成工作台原型说明 | [`docs/development/frontend-prototype.md`](docs/development/frontend-prototype.md) |
| 生成任务 API 草案 | [`docs/api/generation-workbench.md`](docs/api/generation-workbench.md) |

## 目录结构

## 顶层目录

- `frontend/`：Vue 3 前端工作台、审核和管理界面。`src/features/` 按业务模块组织页面及模块内逻辑；`src/shared/api/` 集中管理接口客户端；`src/shared/components/` 等存放跨模块共享能力。
- `backend/business-api/`：Java Spring Boot 业务服务，负责认证授权、业务规则、数据归属、任务与素材审核等。
- `backend/ai-orchestrator/`：Python FastAPI AI 服务，负责模型适配、LangGraph 流程、MCP 工具、记忆、多智能体及 RAG 能力的逐步集成。
- `database/`：数据库迁移和初始化种子数据。
- `docs/`：架构、API、工作流和开发指南，详见文档导航。
- `infra/`：本地开发及部署相关基础设施配置。

具体技术版本、服务通信协议、模块内细分结构和部署方式以项目文档及依赖配置为准。
