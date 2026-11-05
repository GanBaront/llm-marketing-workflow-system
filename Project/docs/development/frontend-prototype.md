# AI 生成工作台前端原型

## 代码入口

- 页面：[`GenerationWorkbench.vue`](../../frontend/src/features/generation/GenerationWorkbench.vue)
- 页面状态与轮询：[`useGenerationWorkbench.ts`](../../frontend/src/features/generation/useGenerationWorkbench.ts)
- 任务中心：[`TaskCenter.vue`](../../frontend/src/features/tasks/TaskCenter.vue)
- 营销活动：[`CampaignManagement.vue`](../../frontend/src/features/campaigns/CampaignManagement.vue)
- 页面样式：[`GenerationWorkbench.scss`](../../frontend/src/features/generation/GenerationWorkbench.scss)
- 后台布局：[`AppLayout.vue`](../../frontend/src/shared/layouts/AppLayout.vue)
- 路由：[`router/index.ts`](../../frontend/src/app/router/index.ts)
- 主题变量：[`_variables.scss`](../../frontend/src/styles/_variables.scss)
- 生成任务 API 草案：[generation-workbench.md](../api/generation-workbench.md)

## 本地运行

```powershell
cd Project/frontend
npm install
npm run dev
```

生产构建：`npm run build`。

## 当前范围

- 已实现 PC 优先的后台布局、窄屏适配和 AI 内容生成工作台交互原型。
- 商品列表、生成任务创建及任务状态查询已连接 Spring Boot API。
- 商品管理和品牌管理页面已连接 Spring Boot；商品事实可按来源维护，只有已确认事实进入文案生成。
- 任务中心按状态或商品筛选历史任务，活动任务自动刷新；详情复用任务查询接口。
- 营销活动支持分步创建/编辑，并可将活动目标、客群、渠道和主题带入文案生成。
- 商品、生成任务、候选和质量检查已连接 MySQL；仅文案模式调用 FastAPI + LangGraph 与 OpenAI 兼容模型。图像和图文协同模式暂未接入。
- 页面按 API 任务状态展示进度、结果和失败重试；未接入的生成模式不可选择，也不展示模拟生成图。
- 接口字段和演示边界见 [生成任务 API 草案](../api/generation-workbench.md)。
